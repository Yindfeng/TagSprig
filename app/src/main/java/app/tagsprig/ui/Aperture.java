package app.tagsprig.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.widget.ImageButton;

/** Six overlapping blades, drawn in a 36-unit lens. Recreate at the closed stop. */
@android.annotation.SuppressLint("ViewConstructor")
public final class Aperture extends android.view.View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leaf = new Path();
    private final Path lens = new Path();
    private final boolean night;
    private float time;
    private ValueAnimator clock;

    public Aperture(Context context, boolean dark) {
        super(context);
        setFocusable(true);
        night = dark;
        time = 600;
        lens.addCircle(0, 0, 18, Path.Direction.CW);
    }

    @Override public CharSequence getAccessibilityClassName() { return ImageButton.class.getName(); }

    public void close(Runnable change) {
        if (!isEnabled()) return;
        setEnabled(false);
        if (!Motion.enabled(getContext())) change.run();
        else play(0, 265, change);
    }

    public void open() {
        if (Motion.enabled(getContext())) play(265, 600, null);
    }

    private void play(int from, int to, Runnable end) {
        if (clock != null) clock.cancel();
        time = from;
        clock = ValueAnimator.ofFloat(from, to);
        clock.setDuration(to - from);
        clock.setInterpolator(null);
        clock.addUpdateListener(a -> {
            time = (float)a.getAnimatedValue();
            invalidate();
        });
        if (end != null) clock.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (!cancelled && isAttachedToWindow()) end.run();
            }
        });
        clock.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (clock != null) clock.cancel();
        super.onDetachedFromWindow();
    }

    private float ease(float x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) / 48f;
        float close = ease((time - 80) / 160) - ease((time - 300) / 200);
        c.translate(getWidth()/2f, getHeight()/2f + s * (ease(time/80) - ease((time-80)/100)));
        c.scale(s,s);
        int bg = night ? 0xff26302e : 0xfffff4dd;
        int gold = night ? 0xffffdc95 : 0xffdc7a25;
        c.clipPath(lens);
        paint.setColor(bg);
        c.drawCircle(0,0,18,paint);
        leaf.reset();
        leaf.moveTo(12 * (1-close),0);
        leaf.quadTo(12,7,3,21);
        leaf.lineTo(23,17);
        leaf.lineTo(21,-10);
        leaf.close();
        c.save();
        c.rotate(38*close);
        for (int i=0;i<6;i++) {
            paint.setColor(night ? (i%2==0 ? 0xff606961 : 0xff4f5956)
                    : (i%2==0 ? 0xffe1ceb0 : 0xffeee1cb));
            c.drawPath(leaf,paint);
            paint.setStrokeWidth(.55f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(night ? 0xff303635 : 0xffc6b9a1);
            c.drawPath(leaf,paint);
            paint.setStyle(Paint.Style.FILL);
            c.rotate(60);
        }
        c.restore();
        c.scale(1-close,1-close);
        paint.setColor(bg);
        c.drawCircle(0,0,12,paint);
        paint.setColor(gold);
        if (night) {
            c.drawCircle(-1,0,7.6f,paint);
            paint.setColor(bg);
            c.drawCircle(2,-2.8f,7.25f,paint);
            paint.setColor(gold);
            for (int i=0;i<3;i++) {
                float radius = time<265 ? 1-ease(time/85) : ease((time-490-i*21)/68);
                float x=i==2 ? -6 : 6+i*2, y=i==0 ? 2 : -6;
                c.drawOval(x-radius*.6f,y-radius*1.6f,x+radius*.6f,y+radius*1.6f,paint);
                c.drawOval(x-radius*1.6f,y-radius*.6f,x+radius*1.6f,y+radius*.6f,paint);
            }
        } else {
            c.drawCircle(0,0,5,paint);
            paint.setStrokeWidth(1.5f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i=0;i<8;i++) {
                c.drawLine(7.5f,0,10-close*2,0,paint);
                c.rotate(45);
            }
        }
    }
}