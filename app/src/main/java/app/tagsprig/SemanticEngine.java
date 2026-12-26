package app.tagsprig;

import android.content.Context;
import android.graphics.ImageDecoder;
import android.graphics.ColorSpace;
import android.net.Uri;
import android.util.LruCache;
import android.graphics.Bitmap;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Both encoders use the same pinned Chinese-CLIP projection space. All calls run on workers. */
final class SemanticEngine implements AutoCloseable {
    private static final int EDGE = 224;
    private static final float[] MEAN = {.48145466f, .4578275f, .40821073f};
    private static final float[] STD = {.26862954f, .26130258f, .27577711f};
    private static final Pattern TOKENS = Pattern.compile("\\p{IsHan}|[\\p{L}&&[^\\p{IsHan}]][\\p{L}\\p{N}&&[^\\p{IsHan}]]*|[\\p{N}]+|[^\\s\\p{C}]");
    private final Context context;
    private final Map<String,Integer> vocabulary = new HashMap<>();
    private static final LruCache<String, float[]> CACHE = new LruCache<>(512);
    private final OrtEnvironment environment;
    private final OrtSession session;
    private boolean closed;

    SemanticEngine(Context context) throws Exception {
        this.context = context.getApplicationContext();
        File folder = EnhanceModel.openVerified(context);
        boolean success = false;
        try {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(new File(folder, EnhanceModel.VOCAB)), StandardCharsets.UTF_8))) {
                // Only LF and CR delimit words. Some tokens are themselves Unicode separators.
                String word;
                int id = 0;
                while ((word = reader.readLine()) != null) vocabulary.put(word, id++);
            }
            environment = OrtEnvironment.getEnvironment();
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(2);
                options.setInterOpNumThreads(1);
                options.setCPUArenaAllocator(false);
                session = environment.createSession(new File(folder, EnhanceModel.MODEL).getPath(), options);
            }
            success = true;
        } finally {
            if (!success) EnhanceModel.release();
        }
    }

    static void clearCache() { CACHE.evictAll(); }

    // Relative display bands, not probabilities. We retain the other candidates for expansion.
    static boolean nearBest(float top, float score, boolean byImage) {
        return score >= top - (byImage ? .10f : .03f);
    }

    static float similarity(float[] a, float[] b) {
        if (a.length != b.length) throw new IllegalArgumentException("向量维度不一致");
        float score = 0;
        for (int i = 0; i < a.length; i++) score += a[i] * b[i];
        return score;
    }

    float[] text(String phrase) throws OrtException {
        if (phrase.trim().isEmpty()) throw new IllegalArgumentException("请输入描述");
        phrase = phrase.trim();
        switch (phrase) {
            case "人像": case "肖像": case "人物": case "人脸": case "人物肖像": case "人像照片":
                phrase = "一张人物肖像，面部清晰可见"; break;
            case "风景": case "风光": phrase = "一张自然风景照片"; break;
            case "美食": phrase = "一张美食的照片"; break;
        }
        return infer(tokens(phrase), new float[3 * EDGE * EDGE], "text_embeds");
    }

    float[] image(GalleryLibrary.Photo photo) throws IOException, OrtException {
        String key = photo.identity + "/" + SmartIndex.revision(photo);
        float[] cached = CACHE.get(key);
        if (cached != null) return cached;
        float[] result = image(photo.uri);
        CACHE.put(key, result);
        return result;
    }

    float[] image(Uri uri) throws IOException, OrtException {
        ImageDecoder.Source source = ImageDecoder.createSource(context.getContentResolver(), uri);
        Bitmap scaled = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            decoder.setTargetSize(EDGE, EDGE);
        });
        int[] pixels = new int[EDGE * EDGE];
        scaled.getPixels(pixels, 0, EDGE, 0, 0, EDGE, EDGE);
        scaled.recycle();
        float[] input = new float[3 * pixels.length];
        for (int c = 0; c < 3; c++) {
            for (int i = 0; i < pixels.length; i++) {
                int channel = pixels[i] >> (16 - 8 * c) & 255;
                input[c * pixels.length + i] = (channel / 255f - MEAN[c]) / STD[c];
            }
        }
        return infer(new long[]{101, 102}, input, "image_embeds");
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
                if (!(length > 0) || !Float.isFinite(length)) throw new IllegalStateException("Invalid model output");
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
                int end = Math.min(start + 100, word.length());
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

    @Override public void close() {
        if (closed) return;
        closed = true;
        try { session.close(); }
        catch (OrtException ignored) { }
        finally { EnhanceModel.release(); }
    }
}
