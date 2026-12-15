package app.tagsprig;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.camera.view.PreviewView;
import java.util.Collections;

/** Keep the preview, overlay and both sides of the comparison in one portrait viewport. */
final class RetakeFrame extends FrameLayout {
    final PreviewView preview;
    private final ImageView original;
    private final ImageView captured;
    private final SeekBar divider;
    private final TextView before, after;

    RetakeFrame(Context context) {
        super(context);
        AlbumUi ui = new AlbumUi(context);
        setLayoutDirection(LAYOUT_DIRECTION_LTR); // The original stays on the physical left.
        setBackground(ui.bg(ui.ink, 20));
        setClipToOutline(true);
        preview = new PreviewView(context);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        addView(preview);
        captured = photoLayer(context);
        original = photoLayer(context);
        before = label(ui, "旧照", Gravity.START);
        after = label(ui, "新照", Gravity.END);
        divider = new Divider(context, ui);
        divider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                clipOriginal();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        addView(divider, new LayoutParams(-1, -1, Gravity.CENTER));
        divider.setVisibility(GONE);
    }

    private TextView label(AlbumUi ui, String text, int side) {
        TextView label = ui.text(text, 12, false);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(Color.WHITE);
        label.setBackground(ui.bg(0xA0000000, 14));
        LayoutParams bounds = new LayoutParams(ui.dp(54), ui.dp(28), Gravity.TOP | side);
        bounds.topMargin = bounds.leftMargin = bounds.rightMargin = ui.dp(12);
        label.setVisibility(INVISIBLE);
        addView(label, bounds);
        return label;
    }

    private ImageView photoLayer(Context context) {
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(image);
        return image;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int unit = Math.min(MeasureSpec.getSize(widthSpec) / 3, MeasureSpec.getSize(heightSpec) / 4);
        super.onMeasure(MeasureSpec.makeMeasureSpec(3 * unit, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(4 * unit, MeasureSpec.EXACTLY));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (divider.getVisibility() == VISIBLE) clipOriginal();
    }

    void setOriginal(Bitmap bitmap) {
        original.setImageBitmap(bitmap);
    }

    void preview(int opacity) {
        divider.setVisibility(GONE);
        before.setVisibility(INVISIBLE);
        after.setVisibility(INVISIBLE);
        captured.setImageDrawable(null);
        original.setClipBounds(null);
        original.setAlpha(opacity / 100f);
        preview.setVisibility(VISIBLE);
    }

    void compare(Bitmap photo, int position) {
        preview.setVisibility(INVISIBLE);
        captured.setImageBitmap(photo);
        original.setAlpha(1f);
        divider.setProgress(position);
        divider.setVisibility(VISIBLE);
        clipOriginal();
    }

    int position() {
        return divider.getProgress();
    }

    private void clipOriginal() {
        int right = Math.round(getWidth() * position() / 100f);
        LayoutParams bounds = (LayoutParams) before.getLayoutParams();
        int space = bounds.width + 2 * bounds.leftMargin;
        before.setVisibility(right >= space ? VISIBLE : INVISIBLE);
        after.setVisibility(getWidth() - right >= space ? VISIBLE : INVISIBLE);
        original.setClipBounds(new Rect(0, 0, right, getHeight()));
    }

    /** Native range gestures and keyboard support, with a full-height vertical thumb. */
    @android.annotation.SuppressLint("AppCompatCustomView") // Platform theme and fully custom track and thumb.
    private static final class Divider extends SeekBar {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius;

        Divider(Context context, AlbumUi ui) {
            super(context);
            setMax(100);
            setThumb(null);
            setProgressDrawable(null);
            setBackground(null);
            setPadding(0, 0, 0, 0);
            setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            setContentDescription("拖动对比，左侧旧照，右侧新照");
            radius = ui.dp(19);
            paint.setStrokeWidth(ui.dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            // Allow dragging the handle back from either edge. Back gestures still work above and below it.
            int reach = Math.round(radius * 1.5f);
            setSystemGestureExclusionRects(Collections.singletonList(
                    new Rect(0, h / 2 - reach, w, h / 2 + reach)));
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() * getProgress() / 100f;
            float y = getHeight() / 2f;
            paint.setColor(Color.WHITE);
            canvas.drawLine(x, 0, x, getHeight(), paint);
            x = Math.max(radius, Math.min(getWidth() - radius, x));
            canvas.drawCircle(x, y, radius, paint);
            paint.setColor(Color.BLACK);
            for (int sign = -1; sign <= 1; sign += 2) {
                float tip = x + sign * radius * .52f;
                float tail = x + sign * radius * .22f;
                canvas.drawLine(tail, y - radius * .32f, tip, y, paint);
                canvas.drawLine(tail, y + radius * .32f, tip, y, paint);
            }
        }
    }
}
