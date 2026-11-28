package app.tagsprig;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.io.*;
import java.time.*;
import static org.junit.Assert.*;

public class PhotoRecognitionTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private PhotoQuery query(String text) {
        return PhotoQuery.parse(text, 0, 0, LocalDate.now(), ZoneId.systemDefault());
    }

    @Test public void recognizesChineseAndLatinTextAndRejectsPinkDocumentAsSweet() throws Exception {
        File file = File.createTempFile("sample", ".png", context.getCacheDir());
        try (SemanticModel model = new SemanticModel(context); PhotoAnalyzer analyzer = new PhotoAnalyzer(model)) {
            Bitmap bitmap = Bitmap.createBitmap(920, 320, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(0xffffbbd6);
            Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            ink.setColor(Color.BLACK);
            ink.setTextSize(82);
            canvas.drawText("周末车票", 50, 128, ink);
            canvas.drawText("TRAIN 2026", 50, 248, ink);
            try (OutputStream out = new FileOutputStream(file)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); }
            bitmap.recycle();
            PhotoFeatures f = analyzer.read(context.getContentResolver(), Uri.fromFile(file));
            assertTrue("Both bundled models should run offline", f.complete);
            assertTrue("OCR: " + f.text, query("粉色 文字：车票").matches("img", f));
            assertTrue(query("train").matches("img", f));
            assertFalse(query("甜美系").matches("甜美系.png", f));
        } finally { file.delete(); }
    }

    @Test public void identifiesPinkRoseWithoutKeywordsInFilename() throws Exception {
        try (SemanticModel model = new SemanticModel(context); PhotoAnalyzer analyzer = new PhotoAnalyzer(model)) {
            PhotoFeatures f = readAsset(analyzer, "17158274118_00ec99a23c.jpg");
            assertTrue(f.complete);
            assertTrue(query("甜美系").matches("img", f));
            assertTrue(f.similarity(model.text("玫瑰花特写")) > f.similarity(model.text("一杯咖啡")) + .03f);
            GalleryLibrary.Photo rose = sample(f), annotated = sample(null), expired = sample(f);
            annotated.annotation = "玫瑰花特写";
            expired.time -= 14L * 24 * 3600 * 1000;
            PhotoSearch.Results result = new PhotoSearch(model).find(query("最近一周拍的玫瑰花特写"),
                    java.util.Arrays.asList(rose, expired, annotated));
            assertEquals(java.util.Arrays.asList(annotated, rose), result.photos);
            assertEquals("自定义词", result.reasons.get(annotated));
            assertEquals("画面相似", result.reasons.get(rose));
        }
    }

    @Test public void formalPortraitIsSearchableBySceneWithoutBecomingSweetFromASmile() throws Exception {
        try (SemanticModel model = new SemanticModel(context); PhotoAnalyzer analyzer = new PhotoAnalyzer(model)) {
            PhotoFeatures f = readAsset(analyzer, "formal-portrait.jpg");
            assertTrue(f.complete);
            assertTrue(f.portrait);
            assertFalse(f.sweet);
            assertTrue(f.similarity(model.text("身穿宇航服的人")) > f.similarity(model.text("一杯咖啡")));
        }
    }

    private PhotoFeatures readAsset(PhotoAnalyzer analyzer, String name) throws Exception {
        File file = File.createTempFile("sample", ".jpg", context.getCacheDir());
        try {
            try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(name);
                 OutputStream out = new FileOutputStream(file)) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            return analyzer.read(context.getContentResolver(), Uri.fromFile(file));
        } finally { file.delete(); }
    }

    private GalleryLibrary.Photo sample(PhotoFeatures f) {
        GalleryLibrary.Photo p = new GalleryLibrary.Photo();
        p.searchName = "img.jpg";
        p.time = System.currentTimeMillis();
        p.features = f;
        return p;
    }
}
