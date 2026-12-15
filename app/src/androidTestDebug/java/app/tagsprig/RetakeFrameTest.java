package app.tagsprig;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.ContextThemeWrapper;
import android.view.View.MeasureSpec;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class RetakeFrameTest {
    @Test public void compareClipsOnlyTheOriginalAndKeepsTheCenterCrop() {
        android.app.Instrumentation test = InstrumentationRegistry.getInstrumentation();
        test.runOnMainSync(() -> {
            RetakeFrame frame = new RetakeFrame(new ContextThemeWrapper(
                    test.getTargetContext(), R.style.RetakeTheme));
            // A 600px red center in a landscape image should fill the portrait frame.
            Bitmap original = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888);
            original.eraseColor(Color.GREEN);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setColor(Color.RED);
            new Canvas(original).drawRect(500, 0, 1100, 800, paint);
            Bitmap photo = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888);
            photo.eraseColor(Color.BLUE);
            frame.setOriginal(original);
            frame.preview(25);
            frame.compare(photo, 50);
            frame.measure(MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(1200, MeasureSpec.EXACTLY));
            assertEquals(600, frame.getMeasuredWidth());
            assertEquals(800, frame.getMeasuredHeight());
            frame.layout(0, 0, 600, 800);
            Bitmap result = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            frame.draw(canvas);
            assertEquals(Color.RED, result.getPixel(80, 520));
            assertEquals(Color.BLUE, result.getPixel(520, 520));
            frame.compare(photo, 0);
            frame.draw(canvas);
            assertEquals(Color.BLUE, result.getPixel(80, 520));
            frame.compare(photo, 100);
            frame.draw(canvas);
            assertEquals(Color.RED, result.getPixel(520, 520));
        });
    }
}
