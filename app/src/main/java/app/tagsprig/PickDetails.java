package app.tagsprig;

import android.graphics.Bitmap;
import android.graphics.Rect;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import java.util.List;
import java.util.concurrent.ExecutionException;

/** Check only the displayed frame. Hints never set a keep or trash decision. */
final class PickDetails implements AutoCloseable {
    private FaceDetector detector;

    String inspect(Bitmap image) throws InterruptedException {
        try {
            if (detector == null) {
                detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).build());
            }
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(image, 0)));
            boolean soft = false;
            for (Face face : faces) {
                Rect box = new Rect(face.getBoundingBox());
                if (!box.intersect(0, 0, image.getWidth(), image.getHeight()) || box.width() < 100) continue;
                Float left = face.getLeftEyeOpenProbability(), right = face.getRightEyeOpenProbability();
                if (Math.abs(face.getHeadEulerAngleY()) < 18 && left != null && right != null
                        && left < .25f && right < .25f) return faces.size() > 1 ? "有人可能闭眼" : "可能闭眼";
                soft |= lowDetail(image, box);
            }
            if (soft) return "面部细节偏少，双击放大查看";
        } catch (ExecutionException | RuntimeException ignored) {
            // A detector failure shouldn't interrupt manual picking.
        }
        return "双击照片放大查看";
    }

    private boolean lowDetail(Bitmap image, Rect area) {
        int w = area.width(), h = area.height();
        if (h < 100) return false;
        int[] pixels = new int[w * h];
        image.getPixels(pixels, 0, w, area.left, area.top, w, h);
        long energy = 0;
        int count = 0;
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            pixels[i] = (77 * ((c >> 16) & 255) + 150 * ((c >> 8) & 255) + 29 * (c & 255)) >> 8;
        }
        for (int y = h / 5; y < h * 4 / 5; y += 2) {
            for (int x = w / 5; x < w * 4 / 5; x += 2) {
                int i = y * w + x;
                int laplace = 4 * pixels[i] - pixels[i-1] - pixels[i+1] - pixels[i-w] - pixels[i+w];
                energy += laplace * laplace;
                count++;
            }
        }
        return energy < 28L * count;
    }

    public void close() {
        if (detector != null) detector.close();
    }
}
