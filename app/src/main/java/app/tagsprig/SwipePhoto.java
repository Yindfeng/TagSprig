package app.tagsprig;

import app.tagsprig.ui.Motion;
import android.app.Activity;
import android.graphics.Bitmap;
import android.view.*;
import android.widget.*;
import app.tagsprig.ui.AlbumUi;
import java.util.function.Consumer;

/** Moving left keeps, moving right queues for review. Only release commits a swipe. */
@android.annotation.SuppressLint("ViewConstructor") // Created with a host callback, never inflated.
final class SwipePhoto extends FrameLayout {
    private final ImageView picture;
    private final TextView badge;
    private final GestureDetector taps;
    private final int slop, danger;
    private final AlbumUi ui;
    private final Consumer<Boolean> decide;
    private float downX, downY;
    private boolean ignore, zoom, sliding, exiting, ready, doubleTapped;

    SwipePhoto(Activity host, AlbumUi ui, Consumer<Boolean> decide) {
        super(host);
        this.ui = ui;
        this.decide = decide;
        slop = ViewConfiguration.get(host).getScaledTouchSlop();
        danger = host.getColor(R.color.danger);

        View paper = new View(host);
        paper.setBackground(ui.bg(ui.surface, 18));
        paper.setRotation(-1.2f);
        paper.setScaleX(.97f);
        paper.setScaleY(.97f);
        addView(paper, -1, -1);
        picture = new ImageView(host);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                if (picture.getDrawable() == null) return;
                int w = v.getWidth(), h = v.getHeight();
                float aspect = picture.getDrawable().getIntrinsicWidth() / (float) picture.getDrawable().getIntrinsicHeight();
                int x = Math.max(0, Math.round((w - h * aspect) / 2));
                int y = Math.max(0, Math.round((h - w / aspect) / 2));
                outline.setRoundRect(x, y, w - x, h - y, ui.dp(AlbumUi.PHOTO));
            }
        });
        picture.setClipToOutline(true);
        addView(picture, -1, -1);
        badge = ui.text("", 18, true);
        badge.setPadding(ui.dp(22), ui.dp(10), ui.dp(22), ui.dp(10));
        badge.setVisibility(INVISIBLE);
        addView(badge, new LayoutParams(-2, -2, Gravity.CENTER));
        taps = new GestureDetector(host, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                ignore = true;
                doubleTapped = true;
                return true;
            }
        });
        setOnClickListener(v -> {
            if (ready && !exiting) setZoom(!zoom, downX > 0 ? downX : getWidth() / 2f,
                    downY > 0 ? downY : getHeight() / 2f);
        });
    }

    private void setZoom(boolean enabled, float x, float y) {
        zoom = enabled;
        picture.setPivotX(x);
        picture.setPivotY(y);
        picture.setScaleX(zoom ? 2.5f : 1);
        picture.setScaleY(zoom ? 2.5f : 1);
        picture.setTranslationX(0);
        picture.setTranslationY(0);
    }

    void show(Bitmap bitmap, String name) {
        picture.animate().cancel();
        picture.setImageBitmap(bitmap);
        picture.invalidateOutline();
        picture.setRotation(0);
        picture.setAlpha(1f);
        badge.setVisibility(INVISIBLE);
        setZoom(false, 0, 0);
        ready = bitmap != null;
        if (ready && Motion.enabled(getContext())) {
            picture.setPivotX(getWidth()/2f);
            picture.setPivotY(getHeight()/2f);
            picture.setScaleX(.965f);
            picture.setScaleY(.965f);
            picture.animate().scaleX(1).scaleY(1).setDuration(175).start();
        }
        exiting = false;
        setContentDescription(name + "，双击放大或还原");
    }

    private void feedback(float dx) {
        boolean keep = dx < 0;
        badge.setText(keep ? "保留" : "待删除");
        badge.setTextColor(keep ? ui.accent : danger);
        badge.setBackground(ui.bg(keep ? ui.pale : getContext().getColor(R.color.danger_tint), 30));
        badge.setAlpha(Math.min(1f, Math.abs(dx) / (getWidth() * .18f)));
        badge.setVisibility(VISIBLE);
        picture.setTranslationX(dx);
        picture.setRotation(5f * dx / getWidth());
    }

    void choose(boolean keep) {
        if (exiting || !ready) return;
        exiting = true;
        if (zoom) setZoom(false, 0, 0);
        performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        float direction = keep ? -1 : 1;
        picture.animate().translationX(direction * getWidth()).rotation(direction * 6)
                .alpha(0f).setDuration(Motion.duration(getContext(),185)).withEndAction(() -> decide.accept(keep)).start();
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (exiting || !ready) return true;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            ignore = false;
            sliding = false;
            picture.animate().cancel();
            if (!zoom) setZoom(false, 0, 0);
            downX = e.getX();
            downY = e.getY();
        }
        taps.onTouchEvent(e);
        if (doubleTapped) {
            doubleTapped = false;
            performClick();
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) ignore = true;
        float dx = e.getX() - downX, dy = e.getY() - downY;
        if (action == MotionEvent.ACTION_MOVE && !ignore) {
            if (zoom) {
                float x = picture.getTranslationX() + dx, y = picture.getTranslationY() + dy;
                picture.setTranslationX(Math.max((picture.getPivotX() - getWidth()) * 1.5f,
                        Math.min(picture.getPivotX() * 1.5f, x)));
                picture.setTranslationY(Math.max((picture.getPivotY() - getHeight()) * 1.5f,
                        Math.min(picture.getPivotY() * 1.5f, y)));
                downX = e.getX();
                downY = e.getY();
            } else {
                if (!sliding && Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) ignore = true;
                if (Math.abs(dx) > slop && !ignore) {
                    sliding = true;
                    feedback(dx);
                }
            }
        }
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && !zoom) {
            if (action == MotionEvent.ACTION_UP && !ignore && sliding && Math.abs(dx) > getWidth() * .23f
                    && Math.abs(dx) > Math.abs(dy)) choose(dx < 0);
            else {
                badge.setVisibility(INVISIBLE);
                picture.animate().translationX(0).rotation(0).setDuration(Motion.duration(getContext(),210))
                        .setInterpolator(new android.view.animation.OvershootInterpolator(.8f)).start();
            }
        }
        return true;
    }
}
