package app.tagsprig;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.widget.LinearLayout;
import app.tagsprig.ui.AlbumUi;
import app.tagsprig.ui.Motion;
import java.util.List;
import java.util.function.Consumer;

/** The targets never move. Two independently eased edges form the traveling selection. */
@android.annotation.SuppressLint("ViewConstructor")
final class FluidBar extends LinearLayout {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bridge = new Path();
    private final AlbumUi ui;
    private final int fill, onFill;
    private float head, tail, progress = 1;
    private int active = -1, previous = -1;
    private ValueAnimator transition;

    FluidBar(Context context, List<GallerySection> sections, Consumer<GallerySection> select) {
        super(context);
        ui = new AlbumUi(context);
        fill = ui.accent;
        onFill = ui.paper;
        setBackground(ui.bg(ui.surface & 0xffffff | 0xf5000000, 48));
        setElevation(ui.dp(5));
        setPadding(ui.dp(5),0,ui.dp(5),0);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        for (GallerySection section : sections) {
            Target item = new Target(context, section);
            item.setOnClickListener(v -> select.accept(section));
            addView(item, new LayoutParams(0,-1,1));
        }
    }

    void select(GallerySection section) {
        int index = -1;
        for (int i=0;i<getChildCount();i++) {
            Target target = (Target)getChildAt(i);
            target.setSelected(target.section == section);
            if (target.isSelected()) index = i;
        }
        if (active == index) return;
        if (transition != null) transition.cancel();
        previous = active;
        active = index;
        if (previous < 0 || active < 0 || !Motion.enabled(getContext()) || !isShown()) {
            head = tail = active;
            progress = 1;
            refresh();
            return;
        }
        float from = (head+tail)/2;
        transition = ValueAnimator.ofFloat(0,1);
        transition.setDuration(280);
        transition.setInterpolator(null);
        transition.addUpdateListener(a -> {
            progress = (float)a.getAnimatedValue();
            head = from + (active-from)*ease(progress/.78f);
            tail = from + (active-from)*ease((progress-.14f)/.86f);
            refresh();
        });
        transition.start();
    }

    private float ease(float v) {
        v = Math.min(1,Math.max(0,v));
        return v*v*(3-2*v);
    }

    private void refresh() {
        invalidate();
        for (int i=0;i<getChildCount();i++) getChildAt(i).invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        if (transition != null) transition.end();
        super.onDetachedFromWindow();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (active >= 0) {
            float unit = (getWidth()-2*getPaddingLeft())/(float)getChildCount();
            float y = getHeight()/2f, r = Math.min(y-ui.dp(5),unit*.47f);
            float left = getPaddingLeft()+unit*Math.min(head,tail)+ui.dp(1);
            float right = getPaddingLeft()+unit*(Math.max(head,tail)+1)-ui.dp(1);
            float waist = Math.min(r*.52f, Math.abs(head-tail)*unit*.24f);
            float a = left+r, b = right-r, mid = (a+b)/2;
            bridge.reset();
            bridge.moveTo(a,y-r);
            bridge.cubicTo(mid,y-r,mid,y-r+waist,b,y-r);
            bridge.arcTo(right-2*r,y-r,right,y+r,-90,180,false);
            bridge.cubicTo(mid,y+r,mid,y+r-waist,a,y+r);
            bridge.arcTo(left,y-r,left+2*r,y+r,90,180,false);
            bridge.close();
            ink.setColor(fill);
            canvas.drawPath(bridge,ink);
        }
        super.dispatchDraw(canvas);
    }

    private final class Target extends View {
        final GallerySection section;
        final String title;
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        Target(Context c, GallerySection tab) {
            super(c);
            section = tab;
            title = tab==GallerySection.CALENDAR ? "日历" : tab.title.replace("最近","");
            setContentDescription(tab.title);
            setTooltipText(tab.title);
            setFocusable(true);
            Motion.press(this);
        }

        @Override protected void onDraw(Canvas c) {
            int i = indexOfChild(this);
            float d = getResources().getDisplayMetrics().density;
            float width = getWidth()/d;
            boolean inside = active>=0 && i > Math.min(head,tail)-.46f && i < Math.max(head,tail)+.46f;
            pen.setColor(inside ? onFill : ui.ink);
            c.translate(getWidth()/2f,getHeight()/2f);
            c.scale(d,d);
            float label = i==active ? ease((progress-.55f)/.45f) : i==previous ? 1-ease(progress/.24f) : 0;
            float size = Math.min(15,Math.min((width-34)/2,13*getResources().getConfiguration().fontScale));
            if (size < 10 || getResources().getConfiguration().fontScale > 1.6f) label=0;
            if (label>0) {
                pen.setTextSize(size);
                pen.setStyle(Paint.Style.FILL);
                pen.setAlpha(Math.round(255*label));
                c.drawText(title,14-size, -(pen.ascent()+pen.descent())/2,pen);
                pen.setAlpha(255);
                c.translate(-label*(size+2),0);
            }
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.75f);
            pen.setStrokeCap(Paint.Cap.ROUND);
            float f = i==active ? (float)Math.sin(Math.PI*progress) : 0;
            switch (section) {
                case PHOTOS:
                    c.drawRoundRect(-7+2*f,-10-f,10+2*f,6-f,2,2,pen);
                    c.drawRoundRect(-10,-6,7,10,2,2,pen);
                    c.drawLine(-9,6,-4,1,pen);
                    c.drawLine(-4,1,1,6,pen);
                    c.drawLine(1,6,5,3,pen);
                    break;
                case PICK:
                    for(int j=-1;j<=1;j+=2) {
                        c.save();
                        c.translate(j*(3+(isPressed()?4:0)),0);
                        c.rotate(j*13);
                        c.drawRoundRect(-6,-9,6,9,2,2,pen);
                        c.restore();
                    }
                    break;
                case CALENDAR:
                    c.drawRoundRect(-10,-8,10,10,2,2,pen);
                    c.drawLine(-5,-11,-5,-6,pen);
                    c.drawLine(5,-11,5,-6,pen);
                    c.drawLine(-9,-3,9,-3+10*f,pen);
                    for (int x=-5;x<=5;x+=5) c.drawPoint(x,4,pen);
                    break;
                case ALBUMS:
                    c.drawRoundRect(-10,-8,0,-4,2,2,pen);
                    c.drawRoundRect(-10,-6,10,9,2,2,pen);
                    c.drawLine(-9,-3+6*f,9,-3+6*f,pen);
                    break;
                case RECENT:
                    c.drawCircle(0,0,10,pen);
                    c.drawLine(0,0,5,3,pen);
                    c.rotate(65*f);
                    c.drawLine(0,0,0,-6,pen);
                    break;
                case TRASH:
                    c.drawRoundRect(-7,-5,7,10,2,2,pen);
                    c.drawLine(-2,-1,-2,6,pen);
                    c.drawLine(2,-1,2,6,pen);
                    c.rotate(14*f,8,-8);
                    c.drawLine(-9,-8,9,-8,pen);
                    c.drawLine(-3,-10,3,-10,pen);
                    break;
            }
        }
    }
}