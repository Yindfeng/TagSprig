package app.tagsprig.ui;

import android.animation.*;
import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Transient feedback only. Never defer a data mutation to a decorative animation. */
public final class Motion {
    private Motion() {}
    public static boolean enabled(Context c) {
        return ValueAnimator.areAnimatorsEnabled() &&
                Settings.Global.getFloat(c.getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) != 0f;
    }

    public static int duration(Context c, int ms) {
        return enabled(c) ? ms : 0;
    }

    public static void enter(View v, float distance) {
        v.animate().cancel();
        boolean animate = enabled(v.getContext());
        v.setTranslationY(animate ? distance * v.getResources().getDisplayMetrics().density : 0);
        v.setAlpha(animate ? .74f : 1);
        if (animate) v.animate().translationY(0).alpha(1).setDuration(235)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    public static void expand(View source, View target) {
        if (!Motion.enabled(target.getContext()) || !target.isShown() || target.getWidth()==0) return;
        int[] from = new int[2], to = new int[2];
        source.getLocationOnScreen(from);
        target.getLocationOnScreen(to);
        float k = Math.min(1, Math.min(source.getWidth()/(float)target.getWidth(),
                source.getHeight()/(float)target.getHeight()));
        target.setTranslationX(from[0]-to[0]+(source.getWidth()-target.getWidth())/2f);
        target.setTranslationY(from[1]-to[1]+(source.getHeight()-target.getHeight())/2f);
        target.setScaleX(k);
        target.setScaleY(k);
        target.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).setDuration(290).start();
    }

    public static void pulse(View v, float angle) {
        if (!Motion.enabled(v.getContext())) return;
        v.animate().cancel();
        v.setRotation(angle);
        v.setScaleX(.9f);
        v.setScaleY(.9f);
        v.animate().rotation(0).scaleX(1).scaleY(1).setDuration(290)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
    }

    /** A foreground tint leaves the underlying photo, ripple and selected state intact. */
    public static void feedback(View v) {
        if (v.getForeground() != null) return;
        AlbumUi ui = new AlbumUi(v.getContext());
        android.graphics.drawable.StateListDrawable wash = new android.graphics.drawable.StateListDrawable();
        int ink = ui.ink & 0xffffff;
        wash.addState(new int[]{-android.R.attr.state_enabled}, ui.bg(0, AlbumUi.RADIUS));
        wash.addState(new int[]{android.R.attr.state_pressed}, ui.bg(ink | 0x24000000, AlbumUi.RADIUS));
        wash.addState(new int[]{android.R.attr.state_focused}, ui.bg((ui.accent & 0xffffff) | 0x46000000, AlbumUi.RADIUS));
        wash.addState(new int[]{android.R.attr.state_hovered}, ui.bg(ink | 0x16000000, AlbumUi.RADIUS));
        wash.addState(new int[]{}, ui.bg(0, AlbumUi.RADIUS));
        if (enabled(v.getContext())) {
            wash.setEnterFadeDuration(100);
            wash.setExitFadeDuration(140);
        }
        v.setDefaultFocusHighlightEnabled(false);
        v.setForeground(wash);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // Observe only, always defer clicks to the control.
    public static void press(View v) {
        feedback(v);
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a != 0 && a != 1 && a != 3) return false;
            if (!Motion.enabled(view.getContext())) return false;
            float k = a == 0 ? .965f : 1;
            view.animate().scaleX(k).scaleY(k).setDuration(105).start();
            return false;
        });
    }
}