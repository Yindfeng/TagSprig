package app.tagsprig;

import android.graphics.Bitmap;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import com.google.mlkit.vision.label.*;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.util.*;

/** SDK-owned bundled models only. All calls run on a single worker. */
final class SmartVision implements AutoCloseable {
    private TextRecognizer reader;
    private ImageLabeler labeler;
    private FaceDetector detector;

    private static final Map<String,Integer> labels = new HashMap<>();
    static {
        add(2,"dog|cat|bird|waterfowl|herd|horse|rabbit|fish|pet|cattle|goat|sheep|wildlife|bear|elephant|zebra|insect|duck|butterfly|monkey|deer|mammal|reptile|animal|rodent|turtle|penguin|frog|lion|tiger|squirrel|camel|wolf|kitten|puppy|panda");
        add(3,"food|dish|cuisine|pizza|dessert|fruit|vegetable|lunch|dinner|breakfast|cake|bread|sushi|pastry|meal|snack|rice|noodle|sandwich|hamburger|ice cream|apple|banana|salad|soup");
        add(4,"mountain|beach|ocean|sea|landscape|forest|river|lake|nature|sunset|waterfall|valley|glacier|cliff|hill|horizon|coast|desert|mountain range|national park|wilderness|natural landscape|field|meadow|sunrise");
    }
    private static void add(int code,String words) {
        for (String word : words.split("\\|")) labels.put(word,code);
    }

    String text(Bitmap bitmap) throws Exception {
        if (reader == null) reader = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        String s = SmartRule.normalized(Tasks.await(reader.process(InputImage.fromBitmap(bitmap,0))).getText());
        return s.substring(0,Math.min(s.length(),4096));
    }

    void label(Bitmap bitmap, SmartRule.Facts result) throws Exception {
        if (detector == null) detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).build());
        InputImage image = InputImage.fromBitmap(bitmap,0);
        for (Face face : Tasks.await(detector.process(image))) {
            // Face Detection exposes geometry, not a calibrated probability.
            if (face.getBoundingBox().width() >= bitmap.getWidth() * .12f
                    && face.getLandmark(FaceLandmark.LEFT_EYE)!=null
                    && face.getLandmark(FaceLandmark.RIGHT_EYE)!=null
                    && face.getLandmark(FaceLandmark.NOSE_BASE)!=null
                    && face.getLandmark(FaceLandmark.MOUTH_BOTTOM)!=null) {
                result.category = 1;
                result.confidence = 100;
                return;
            }
        }
        if (labeler == null) labeler = ImageLabeling.getClient(new ImageLabelerOptions.Builder()
                .setConfidenceThreshold(.50f).build());
        float[] scores = new float[5];
        for (ImageLabel label : Tasks.await(labeler.process(image))) {
            Integer code = labels.get(label.getText().toLowerCase(Locale.ROOT));
            if (code != null) scores[code] = Math.max(scores[code],label.getConfidence());
        }
        int best = 0;
        for (int i=2;i<scores.length;i++) if (scores[i]>scores[best]) best = i;
        for (int i=2;i<scores.length;i++) {
            if (i != best && scores[best]-scores[i] < .04f) best = 0;
        }
        result.category = best;
        result.confidence = (int)(scores[best]*100);
    }

    @Override public void close() {
        if (reader != null) reader.close();
        if (detector != null) detector.close();
        if (labeler != null) labeler.close();
    }
}
