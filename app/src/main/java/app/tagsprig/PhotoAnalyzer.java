package app.tagsprig;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/** Used on the indexing thread. ImageDecoder applies EXIF orientation before OCR. */
final class PhotoAnalyzer implements AutoCloseable {
    private static final Set<String> SUBJECTS = new HashSet<>(Arrays.asList("flower", "bouquet", "wreath",
            "cake", "icing", "gelato", "cookie", "stuffed toy", "plush", "doll", "gown", "bride",
            "selfie", "model", "lipstick", "hair", "bangs", "heart", "baby"));
    private final TextRecognizer recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
    private final ImageLabeler labeler = ImageLabeling.getClient(new ImageLabelerOptions.Builder()
            .setConfidenceThreshold(.60f).build());

    PhotoFeatures read(ContentResolver resolver, Uri uri) throws IOException, InterruptedException {
        Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            double scale = Math.min(1d, 1920d / Math.max(width, height));
            decoder.setTargetSize(Math.max(1, (int)(width * scale)), Math.max(1, (int)(height * scale)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        try {
            Bitmap sample = Bitmap.createScaledBitmap(bitmap, 64, 64, true);
            int[] pixels = new int[64 * 64];
            sample.getPixels(pixels, 0, 64, 0, 0, 64, 64);
            if (sample != bitmap) sample.recycle();
            Palette palette = Palette.measure(pixels);
            InputImage image = InputImage.fromBitmap(bitmap, 0);
            boolean complete = true, sweet = false;
            String body = "";
            // A solid pink object or a white document alone is insufficient visual evidence.
            if (palette.pink >= .05 || palette.pastel >= .20 && palette.bright >= .45) {
                try {
                    for (ImageLabel label : Tasks.await(labeler.process(image))) {
                        if (SUBJECTS.contains(label.getText().toLowerCase(Locale.ROOT))) {
                            sweet = true;
                            break;
                        }
                    }
                } catch (ExecutionException ex) { complete = false; }
            }
            try {
                body = PhotoQuery.normalize(Tasks.await(recognizer.process(image)).getText());
            } catch (ExecutionException ex) { complete = false; }
            return new PhotoFeatures(palette.colors, sweet, body, complete);
        } finally { bitmap.recycle(); }
    }

    public void close() {
        recognizer.close();
        labeler.close();
    }
}
