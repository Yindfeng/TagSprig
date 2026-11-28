package app.tagsprig;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Both encoders use the same pinned Chinese-CLIP projection space. All calls run on workers. */
final class SemanticModel implements AutoCloseable {
    private static final int EDGE = 224;
    private static final float[] MEAN = {.48145466f, .4578275f, .40821073f};
    private static final float[] STD = {.26862954f, .26130258f, .27577711f};
    private static final Pattern TOKENS = Pattern.compile("\\p{IsHan}|[\\p{L}&&[^\\p{IsHan}]][\\p{L}\\p{N}&&[^\\p{IsHan}]]*|[\\p{N}]+|[^\\s\\p{C}]");
    private final Context context;
    private final Map<String,Integer> vocabulary = new HashMap<>();
    private OrtEnvironment environment;
    private OrtSession session;
    private float[] sweetPortrait, formalPortrait;
    private boolean closed;

    SemanticModel(Context context) { this.context = context.getApplicationContext(); }

    private void open() throws IOException, OrtException {
        if (closed) throw new IOException("Model closed");
        if (session != null) return;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("clip-vocab.txt"), StandardCharsets.UTF_8))) {
            // The vocabulary contains Unicode line separators as tokens. Split only on LF/CR.
            String word;
            int id = 0;
            while ((word = reader.readLine()) != null) vocabulary.put(word, id++);
        }
        environment = OrtEnvironment.getEnvironment();
        try (AssetFileDescriptor asset = context.getAssets().openFd("clip.onnx");
             FileInputStream file = new FileInputStream(asset.getFileDescriptor());
             OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(2);
            options.setInterOpNumThreads(1);
            options.setCPUArenaAllocator(false);
            MappedByteBuffer model = file.getChannel().map(FileChannel.MapMode.READ_ONLY,
                    asset.getStartOffset(), asset.getLength());
            session = environment.createSession(model, options);
        }
    }

    synchronized float[] text(String phrase) throws IOException, OrtException {
        open();
        return infer(tokens(phrase), new float[3 * EDGE * EDGE], "text_embeds");
    }

    synchronized float[] image(Bitmap original) throws IOException, OrtException {
        open();
        Bitmap scaled = Bitmap.createScaledBitmap(original, EDGE, EDGE, true);
        int[] pixels = new int[EDGE * EDGE];
        scaled.getPixels(pixels, 0, EDGE, 0, 0, EDGE, EDGE);
        if (scaled != original) scaled.recycle();
        float[] input = new float[3 * pixels.length];
        for (int c = 0; c < 3; c++) {
            for (int i = 0; i < pixels.length; i++) {
                int channel = pixels[i] >> (16 - 8 * c) & 255;
                input[c * pixels.length + i] = (channel / 255f - MEAN[c]) / STD[c];
            }
        }
        return infer(new long[]{101, 102}, input, "image_embeds");
    }

    synchronized boolean isSweetPortrait(float[] image, boolean paletteOrSmile) throws IOException, OrtException {
        if (sweetPortrait == null) sweetPortrait = text("清新甜美的生活人像写真");
        if (formalPortrait == null) formalPortrait = text("正式的职业肖像与工作服");
        float sweet = 0, formal = 0;
        for (int i = 0; i < image.length; i++) {
            sweet += image[i] * sweetPortrait[i];
            formal += image[i] * formalPortrait[i];
        }
        return sweet >= (paletteOrSmile ? .345f : .39f) && sweet >= formal + .012f;
    }

    static byte[] pack(float[] vector) {
        float largest = 0;
        for (float v : vector) largest = Math.max(largest, Math.abs(v));
        byte[] packed = new byte[vector.length];
        for (int i = 0; i < vector.length; i++) packed[i] = (byte)Math.round(127 * vector[i] / largest);
        return packed;
    }

    private float[] infer(long[] ids, float[] rgb, String output) throws OrtException {
        long[] mask = new long[ids.length];
        Arrays.fill(mask, 1);
        long[] shape = {1, ids.length};
        try (OnnxTensor tokens = OnnxTensor.createTensor(environment, LongBuffer.wrap(ids), shape);
             OnnxTensor attention = OnnxTensor.createTensor(environment, LongBuffer.wrap(mask), shape);
             OnnxTensor image = OnnxTensor.createTensor(environment, FloatBuffer.wrap(rgb), new long[]{1, 3, EDGE, EDGE})) {
            Map<String,OnnxTensor> inputs = new HashMap<>();
            inputs.put("input_ids", tokens);
            inputs.put("attention_mask", attention);
            inputs.put("pixel_values", image);
            try (OrtSession.Result result = session.run(inputs, Collections.singleton(output))) {
                float[] vector = ((float[][])result.get(0).getValue())[0];
                double norm = 0;
                for (float v : vector) norm += v * v;
                float length = (float)Math.sqrt(norm);
                if (!(length > 0)) throw new IllegalStateException("Invalid model output");
                for (int i = 0; i < vector.length; i++) vector[i] /= length;
                return vector;
            }
        }
    }

    private long[] tokens(String text) {
        List<Integer> ids = new ArrayList<>();
        ids.add(101);
        String basic = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        Matcher matcher = TOKENS.matcher(basic);
        while (matcher.find() && ids.size() < 63) {
            String word = matcher.group();
            int start = 0, before = ids.size();
            while (start < word.length() && ids.size() < 63) {
                int end = word.length();
                Integer id = null;
                while (end > start && id == null) {
                    id = vocabulary.get((start == 0 ? "" : "##") + word.substring(start, end));
                    if (id == null) end--;
                }
                if (id == null) {
                    ids.subList(before, ids.size()).clear();
                    ids.add(100);
                    break;
                }
                ids.add(id);
                start = end;
            }
        }
        ids.add(102);
        long[] result = new long[ids.size()];
        for (int i = 0; i < ids.size(); i++) result[i] = ids.get(i);
        return result;
    }

    public synchronized void close() {
        closed = true;
        if (session != null) {
            try { session.close(); } catch (OrtException ignored) { }
            session = null;
        }
    }
}
