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
        try (PhotoAnalyzer analyzer = new PhotoAnalyzer()) {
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
        File file = File.createTempFile("sample", ".jpg", context.getCacheDir());
        try (PhotoAnalyzer analyzer = new PhotoAnalyzer()) {
            try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets()
                        .open("17158274118_00ec99a23c.jpg"); OutputStream out = new FileOutputStream(file)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            PhotoFeatures f = analyzer.read(context.getContentResolver(), Uri.fromFile(file));
            assertTrue(f.complete);
            assertTrue(query("甜美系").matches("img", f));
        } finally { file.delete(); }
    }
}
