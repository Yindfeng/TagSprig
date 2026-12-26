package app.tagsprig.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A separate hand-drawn vignette. Launcher artwork stays unchanged. */
public final class Robin extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator clock;
    private float phase;
    private int pose;

    public Robin(Context context) {
        super(context);
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    public void pose(int value) { pose=value; invalidate(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (isClickable()) replay();
    }

    public void replay() {
        if (clock != null) clock.cancel();
        phase = 0;
        invalidate();
        if (!Motion.enabled(getContext())) return;
        clock = ValueAnimator.ofFloat(0,1);
        clock.setDuration(650);
        clock.addUpdateListener(a -> { phase=(float)a.getAnimatedValue(); invalidate(); });
        clock.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (clock != null) clock.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(),getHeight())/100f;
        c.translate(getWidth()/2f, getHeight()/2f);
        c.scale(s,s);
        float lift=(float)Math.sin(Math.PI*phase);
        p.setStrokeWidth(3);
        p.setColor(0xff966747);
        c.drawLine(-40,36,41,31,p);
        c.drawLine(-6,26,-6,32,p);
        c.drawLine(9,26,11,31,p);
        p.setColor(0xff729476);
        c.drawOval(24,23,40,30,p);
        c.translate(0,-3*lift);
        c.rotate(-6*lift);
        p.setColor(0xff836550);
        p.setStrokeWidth(8);
        c.drawLine(-12,5,-39,27,p);
        c.drawCircle(0,1,28,p);
        p.setColor(0xfff2d7a8);
        c.drawCircle(4,5,24,p);
        c.save();
        c.rotate(pose*5,7,-17);
        p.setColor(0xff755a4d);
        c.drawCircle(6,-18,22,p);
        c.drawLine(21,-19,31,-20,p);
        p.setColor(0xffdc8953);
        c.drawCircle(11,-14,18,p);
        p.setColor(0xff352f2b);
        float h = 2.8f*Math.max(.14f,Math.min(1,Math.abs(phase-.4f)*13));
        c.drawOval(12,-22-h,17,-22+h,p);
        c.restore();
        c.rotate(34+36*Math.max(0,(float)Math.sin(Math.PI*(phase-.44)/.56)),-12,-6);
        p.setColor(0xff876950);
        c.drawOval(-23,-12,-1,21,p);
        p.setStrokeWidth(2);
        p.setColor(0xffbc946f);
        c.drawLine(-17,0,-15,13,p);
        c.drawLine(-12,0,-10,11,p);
    }
}