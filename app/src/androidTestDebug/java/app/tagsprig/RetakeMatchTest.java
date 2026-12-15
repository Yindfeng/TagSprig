package app.tagsprig;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.*;

public class RetakeMatchTest {
    @Test public void retakeSharesTheGalleryAppAndHasNoLauncherEntry() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("app.tagsprig", app.getPackageName());
        PackageManager pm = app.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(app.getPackageName());
        List<ResolveInfo> entries = pm.queryIntentActivities(launcher, 0);
        assertEquals(1, entries.size());
        assertEquals(GalleryActivity.class.getName(), entries.get(0).activityInfo.name);
        ActivityInfo retake = pm.getActivityInfo(new Intent(app, RetakeActivity.class).getComponent(), 0);
        assertFalse(retake.exported);
        assertEquals(entries.get(0).activityInfo.taskAffinity, retake.taskAffinity);
    }

    private Bitmap facade(int seed, int shift, int brightness) {
        Bitmap picture = Bitmap.createBitmap(192, 256, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(picture);
        canvas.drawColor(Color.LTGRAY);
        canvas.translate(shift, 0);
        Random random = new Random(seed);
        Paint ink = new Paint();
        for (int y = 28; y <= 210; y += 36) {
            for (int x = 12; x <= 160; x += 29) {
                int value = brightness + random.nextInt(155);
                ink.setColor(Color.rgb(value, value, value));
                canvas.drawRect(x, y, x + random.nextInt(12) + 10, y + random.nextInt(13) + 15, ink);
            }
        }
        return picture;
    }

    @Test public void acceptsSmallShiftsAndRejectsUnrelatedStructure() {
        SceneSignature now = new SceneSignature(facade(1, 0, 20));
        assertTrue(now.similarity(new SceneSignature(facade(1, 10, 45))) > 0);
        assertEquals(0, now.similarity(new SceneSignature(facade(291, 0, 20))), 0);
        Bitmap blank = Bitmap.createBitmap(192, 256, Bitmap.Config.ARGB_8888);
        assertEquals(0, now.similarity(new SceneSignature(blank)), 0);
        assertEquals(0, new SceneSignature(blank).similarity(new SceneSignature(blank)), 0);
    }

    @Test public void unknownTimeIsNotPresentedAsACaptureDate() {
        assertEquals("拍摄时间未知", RetakeTime.format(0));
        assertEquals("拍摄时间未知", RetakeTime.format(-1));
    }
}
