package app.tagsprig;

import app.tagsprig.ui.Motion;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.util.LruCache;
import android.util.Size;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.OverScroller;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.media.PhotoUris;
import java.util.*;
import java.util.concurrent.ExecutorService;

/** One viewport, no per-photo views. The same geometry drives paint, touch and accessibility. */
@android.annotation.SuppressLint("ViewConstructor") // Created with the gallery action delegates, never inflated.
final class PhotoGrid extends View {
    interface Actions {
        void open(Photo photo);
        default void selected(int count) {}

    }
    private final Actions actions;
    private final Set<Integer> marked = new LinkedHashSet<>();
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int latest = -1;
    private long changed;

    List<Photo> selectedPhotos() {
        List<Photo> result = new ArrayList<>();
        for (int i : marked) result.add(photos.get(i));
        return result;
    }

    boolean clearSelection() {
        if (marked.isEmpty()) return false;
        marked.clear();
        actions.selected(0);
        invalidate();
        nodes.invalidateRoot();
        return true;
    }

    private void toggle(int i) {
        if (!marked.remove(i)) marked.add(i);
        latest = Motion.enabled(getContext()) ? i : -1;
        changed = android.os.SystemClock.uptimeMillis();
        actions.selected(marked.size());
        invalidate();
        nodes.invalidateVirtualView(i);
    }

    private void check(Canvas c, int i) {
        float f = i == latest ? Math.min(1,(android.os.SystemClock.uptimeMillis()-changed)/170f) : 1;
        float r = Math.min(dest.width()*.19f, 12*getResources().getDisplayMetrics().density);
        float x = dest.right-1.25f*r, y = dest.top+1.25f*r;
        badge.setColor(0xff38624f);
        c.drawCircle(x,y,r,badge);
        badge.setColor(Color.WHITE);
        badge.setStrokeWidth(.18f*r);
        badge.setStrokeCap(Paint.Cap.ROUND);
        float k = Math.min(1,f*3);
        c.drawLine(x-r*.5f,y,x+(-.5f+.36f*k)*r,y+.36f*k*r,badge);
        if (f>1f/3) {
            k = (f*3-1)/2;
            c.drawLine(x-.14f*r,y+.36f*r,x+(-.14f+.68f*k)*r,y+(.36f-.8f*k)*r,badge);
        }
        if (f<1) postInvalidateOnAnimation();
    }
    private final SharedPreferences prefs;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dest = new RectF();
    private final int tint;
    private final float header, gap;
    private List<Photo> photos = Collections.emptyList();
    private PhotoRows[] levels = PhotoRows.index(photos);
    private int level, maxLevel;
    private float offset;
    private final OverScroller fling;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private final Nodes nodes;
    private boolean multi, zooming;
    private int anchor, tapped = -1;
    private float fraction, focus, pitch;
    private ValueAnimator snap;
    private String resumeId;
    private int resumeIndex;
    private float resumeY;
    private final ExecutorService pool;
    private final Map<Integer,CancellationSignal> running = new HashMap<>();
    private final BitSet revealed = new BitSet();
    private final BitSet failed = new BitSet();
    private final LruCache<Integer,Thumb> cache;
    private static final class Thumb {
        long loaded;
        final Bitmap image;
        final int size;
        Thumb(Bitmap image, int size) { this.image = image; this.size = size; }
    }

    PhotoGrid(Context context, SharedPreferences prefs, ExecutorService pool, Actions actions) {
        super(context);
        this.prefs = prefs;
        this.pool = pool;
        this.actions = actions;
        float density = getResources().getDisplayMetrics().density;
        gap = Math.max(1,Math.round(density*1.5f));
        title.setColor(context.getColor(R.color.ink));
        title.setTypeface(Typeface.SERIF);
        title.setTextSize(15 * density * getResources().getConfiguration().fontScale);
        header = Math.round(Math.max(37*density,title.getFontSpacing()+12*density));
        tint = context.getColor(R.color.tint);
        int budget = (int)Math.min(32L<<20,Runtime.getRuntime().maxMemory()/7);
        cache = new LruCache<Integer,Thumb>(budget) {
            @Override protected int sizeOf(Integer i, Thumb t) { return t.image.getAllocationByteCount(); }
        };
        level = Math.min(levels.length-1,Math.max(0,prefs.getInt("photoDensity",1)));
        fling = new OverScroller(context);
        gestures = new GestureDetector(context,new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                int i = hit(e.getX(),e.getY());
                if (i >= 0) tapped = i;
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                int i = hit(e.getX(),e.getY());
                if (i >= 0) {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    toggle(i);
                }
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                scroll(offset + dy);
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                fling.fling(0,Math.round(offset),0,(int)-vy,0,0,0,Math.round(limit()));
                postInvalidateOnAnimation();
                return true;
            }
        });
        pinch = new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                if (photos.isEmpty()) return false;
                begin(d.getFocusX(),d.getFocusY());
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector d) {
                if (!zooming) return false;
                focus = d.getFocusY();
                pitch = clamp(pitch*d.getScaleFactor(),cell(maxLevel),cell(0));
                invalidate();
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d) { settle(); }
        });
        pinch.setQuickScaleEnabled(false);
        pinch.setStylusScaleEnabled(false);
        nodes = new Nodes();
        ViewCompat.setAccessibilityDelegate(this,nodes);
        setFocusable(true);
    }

    private static float clamp(float n,float lo,float hi) { return Math.max(lo,Math.min(n,hi)); }
    private PhotoRows rows() { return levels[level]; }
    private float cell(int l) { return getWidth()/(float)levels[l].columns; }
    private float cell() { return cell(level); }
    private float limit() { return rows().limit(cell(),header,getHeight()); }
    int columns() { return rows().columns; }
    int hit(float x,float y) {
        int i = rows().hit(x,y + offset,cell(),header,false);
        if (i < 0 || x % cell() >= cell()-gap || y+offset-rows().y(i,cell(),header) >= cell()-gap) return -1;
        return i;
    }

    void save(Bundle state) {
        remember();
        state.putString("photoAnchor",resumeId);
        state.putInt("photoPosition",resumeIndex);
        state.putFloat("photoY",resumeY);
    }
    void restore(Bundle state) {
        if (state == null) return;
        resumeId = state.getString("photoAnchor");
        resumeIndex = state.getInt("photoPosition");
        resumeY = state.getFloat("photoY");
    }
    void startOver() { resumeId = null; resumeIndex = 0; resumeY = offset = 0; invalidate(); }
    private void remember() {
        if (photos.isEmpty() || getWidth()==0) return;
        resumeIndex = rows().hit(getWidth()/2f,offset+getHeight()/2f,cell(),header,true);
        resumeId = photos.get(resumeIndex).identity;
        resumeY = (rows().y(resumeIndex,cell(),header) + cell()/2 - offset)/Math.max(1,getHeight());
    }
    private void restorePosition() {
        if (photos.isEmpty() || getWidth() == 0) return;
        if (resumeId != null) {
            int i = Math.min(resumeIndex,photos.size()-1);
            if (!resumeId.equals(photos.get(i).identity)) {
                for (int n=0;n<photos.size();n++)
                    if (resumeId.equals(photos.get(n).identity)) { i=n; break; }
            }
            offset = rows().y(i,cell(),header) + cell()/2 - resumeY*getHeight();
            resumeId = null;
        }
        scroll(offset);
    }
    void show(List<Photo> items) {
        clear();
        photos = items;
        levels = PhotoRows.index(items);
        restorePosition();
        nodes.invalidateRoot();
        invalidate();
    }
    void clear() {
        clearSelection();
        stop();
        remember();
        for (CancellationSignal s : running.values()) s.cancel();
        running.clear();
        cache.evictAll();
        failed.clear();
        revealed.clear();
        photos = Collections.emptyList();
        levels = PhotoRows.index(photos);
        invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        stop();
        if (oldW>0 && oldH>0 && !photos.isEmpty()) {
            float oldCell = oldW/(float)columns();
            resumeIndex = rows().hit(oldW/2f,offset+oldH/2f,oldCell,header,true);
            resumeId = photos.get(resumeIndex).identity;
            resumeY = (rows().y(resumeIndex,oldCell,header)+oldCell/2-offset)/oldH;
        }
        maxLevel = levels.length-1;
        while (maxLevel>1 && cell(maxLevel)<22*getResources().getDisplayMetrics().density) maxLevel--;
        level = Math.min(level,maxLevel);
        restorePosition();
    }
    private void scroll(float y) {
        offset = clamp(y,0,limit());
        invalidate();
    }
    @Override public void computeScroll() {
        if (fling.computeScrollOffset()) {
            scroll(fling.getCurrY());
            postInvalidateOnAnimation();
        }
    }
    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setScrollable(limit()>0);
        if (offset>0) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if (offset<limit()) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args) {
        if (action==AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD || action==AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD) {
            stop();
            scroll(offset+(action==AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD ? .85f : -.85f)*getHeight());
            nodes.invalidateRoot();
            return true;
        }
        return super.performAccessibilityAction(action,args);
    }
    @Override protected int computeVerticalScrollRange() { return Math.round(limit())+getHeight(); }
    @Override protected int computeVerticalScrollOffset() { return Math.round(offset); }
    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
    @Override public boolean performClick() {
        super.performClick();
        if (tapped < 0 || tapped >= photos.size()) return false;
        int index = tapped;
        Photo chosen = photos.get(index);
        tapped = -1;
        if (marked.isEmpty()) actions.open(chosen); else toggle(index);
        return true;
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            multi = false;
            fling.forceFinished(true);
            if (snap != null) snap.end();
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN && !multi) {
            multi = true;
            MotionEvent cancel = MotionEvent.obtain(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            gestures.onTouchEvent(cancel);
            cancel.recycle();
        }
        pinch.onTouchEvent(e);
        if (!multi) {
            gestures.onTouchEvent(e);
            if (tapped >= 0) performClick();
        }
        return true;
    }
    private void stop() {
        fling.forceFinished(true);
        if (snap != null) snap.end();
        zooming = false;
        MotionEvent cancel = MotionEvent.obtain(0,0,MotionEvent.ACTION_CANCEL,0,0,0);
        gestures.onTouchEvent(cancel);
        cancel.recycle();
    }
    private void begin(float x,float y) {
        if (snap != null) snap.end();
        pitch = cell();
        focus = y;
        anchor = rows().hit(x,offset+y,pitch,header,true);
        fraction = (offset+y-rows().y(anchor,pitch,header))/pitch;
        zooming = true;
    }
    private void settle() {
        if (!zooming) return;
        int next=0;
        while (next<maxLevel && pitch < Math.sqrt(cell(next)*cell(next+1))) next++;
        final int target = next;
        snap = ValueAnimator.ofFloat(pitch,cell(target));
        snap.setDuration(Motion.duration(getContext(),205));
        snap.setInterpolator(new DecelerateInterpolator());
        snap.addUpdateListener(a -> {
            pitch = (float)a.getAnimatedValue();
            if (a.getAnimatedFraction()>=1f) {
                level = target;
                offset = anchored(target);
                zooming = false;
                snap = null;
                prefs.edit().putInt("photoDensity",level).apply();
                nodes.invalidateRoot();
            }
            invalidate();
        });
        snap.start();
    }
    private float anchored(int l) {
        float s = cell(l);
        return clamp(levels[l].y(anchor,s,header) + fraction*s - focus,0,levels[l].limit(s,header,getHeight()));
    }
    @Override protected void onDraw(Canvas canvas) {
        if (photos.isEmpty() || getWidth()==0) return;
        if (!zooming) {
            layer(canvas,rows(),cell(),0,offset,255);
            if (running.size()<3 && fling.isFinished()) {
                int next=rows().hit(0,offset+getHeight()+cell(),cell(),header,true);
                for (int i=next;i<Math.min(next+columns(),photos.size()) && running.size()<3;i++)
                    if (cache.get(i)==null) request(i,requested(cell()),null);
            }
            return;
        }
        // Align both layouts on the same image. Only the rows entering/leaving it crossfade.
        int l=0;
        while (l<maxLevel-1 && pitch<cell(l+1)) l++;
        PhotoRows a=levels[l], b=levels[l+1];
        float t=clamp((cell(l)-pitch)/(cell(l)-cell(l+1)),0,1);
        float ax=a.column(anchor)+.5f, bx=b.column(anchor)+.5f;
        float x=ax*cell(l)*(1-t)+bx*cell(l+1)*t;
        float y=(a.y(anchor,cell(l),header)-anchored(l))*(1-t)
                +(b.y(anchor,cell(l+1),header)-anchored(l+1))*t;
        float mix=clamp((t-.28f)/.44f,0,1);
        if (mix>0) layer(canvas,b,pitch,x-bx*pitch,b.y(anchor,pitch,header)-y,Math.round(Math.min(1,2*mix)*255));
        if (mix<1) layer(canvas,a,pitch,x-ax*pitch,a.y(anchor,pitch,header)-y,Math.round((1-mix)*255));
    }
    private void layer(Canvas c,PhotoRows map,float s,float left,float scroll,int alpha) {
        float h = getHeight();
        int edge = requested(s);
        int first = map.groupAt(scroll,s,header);
        title.setAlpha(alpha);
        paint.setColor(tint);
        paint.setAlpha(alpha);
        for (int g=first;g<map.groups.size();g++) {
            float top=map.top(g,s,header)-scroll;
            if (top >= h) break;
            if (top+header>0)
                c.drawText(map.groups.get(g).title,gap,top+(header-title.ascent()-title.descent())/2,title);
            top+=header;
            int start=Math.max(0,(int)(-top/s));
            int base=map.first(g);
            int end=Math.min(map.end(g),base+Math.max(0,(int)Math.ceil((h-top)/s))*map.columns);
            for (int i=base+start*map.columns;i<end;i++) {
                float x=left+(i-base)%map.columns*s;
                if (x+s<=0 || x>=getWidth()) continue;
                float y=top+(i-base)/map.columns*s;
                dest.set(Math.round(x),Math.round(y),Math.round(x+s)-gap,Math.round(y+s)-gap);
                boolean checked = !marked.isEmpty() && marked.contains(i);
                if (checked) {
                    badge.setColor(tint);
                    c.drawRect(dest,badge);
                    dest.inset(s*.045f,s*.045f);
                }
                Thumb thumb=cache.get(i);
                if (thumb==null) c.drawRect(dest,paint);
                else {
                    Bitmap b=thumb.image;
                    int side=Math.min(b.getWidth(),b.getHeight());
                    int dx=(b.getWidth()-side)/2, dy=(b.getHeight()-side)/2;
                    src.set(dx,dy,dx+side,dy+side);
                    if (thumb.loaded != 0 && !zooming) {
                        long age = android.os.SystemClock.uptimeMillis()-thumb.loaded;
                        if (age<155) {
                            paint.setAlpha((int)(alpha*(.66f+.34f*age/155)));
                            postInvalidateOnAnimation();
                        } else thumb.loaded = 0;
                    }
                    c.drawBitmap(b,src,dest,paint);
                    paint.setAlpha(alpha);
                }
                if (checked) check(c,i);
                // Downsize hot large entries too. Otherwise a dense viewport can pin more
                // than the entire LRU and repeatedly evict the same small thumbnails.
                if (thumb==null || (!zooming && (thumb.size<edge || thumb.size>edge*1.24f)))
                    request(i,zooming ? Math.min(edge,160) : edge,thumb);
            }
        }
    }
    private int requested(float s) {
        // Leave space for partly visible rows and landscape sources.
        double pixels = (double)getWidth()*(getHeight()+s*2);
        double scale = Math.min(1.25,Math.sqrt(cache.maxSize()/Math.max(1,8*pixels)));
        return Math.max(48,Math.min(1280,(int)Math.ceil(s*scale)));
    }
    private void request(int i,int edge,Thumb previous) {
        if (running.size()>=12 || running.containsKey(i) || failed.get(i) || pool.isShutdown()) return;
        Photo p=photos.get(i);
        CancellationSignal signal = new CancellationSignal();
        running.put(i,signal);
        pool.execute(() -> {
            Bitmap image=null;
            try {
                if (signal.isCanceled()) return;
                if (previous!=null && previous.size>edge) image=previous.image;
                else if (p.localId!=null || p.document) image=PhotoUris.preview(getContext(),p.uri,edge);
                else {
                    image=getContext().getContentResolver().loadThumbnail(p.uri,new Size(edge,edge),signal);
                    if (image!=null && Math.max(image.getWidth(),image.getHeight())<edge*.65f && !signal.isCanceled()) {
                        try { image=PhotoUris.preview(getContext(),p.uri,edge); }
                        catch (java.io.IOException | RuntimeException ignored) { /* keep provider preview */ }
                    }
                }
                if (image!=null) {
                    float factor=edge/(float)Math.max(image.getWidth(),image.getHeight());
                    if (factor<1f) image=Bitmap.createScaledBitmap(image,Math.max(1,Math.round(image.getWidth()*factor)),
                            Math.max(1,Math.round(image.getHeight()*factor)),true);
                }
            } catch (java.io.IOException | RuntimeException ignored) { /* removed or no longer accessible */ }
            Bitmap result=image;
            if (!signal.isCanceled()) post(() -> {
                if (running.get(i)!=signal) return;
                running.remove(i);
                if (result==null) failed.set(i);
                else {
                    Thumb thumb = new Thumb(result,edge);
                    if (!revealed.get(i) && !zooming && Motion.enabled(getContext()))
                        thumb.loaded = android.os.SystemClock.uptimeMillis();
                    revealed.set(i);
                    cache.put(i,thumb);
                }
                postInvalidateOnAnimation();
            });
        });
    }
    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return nodes.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return nodes.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }
    private final class Nodes extends ExploreByTouchHelper {
        Nodes() { super(PhotoGrid.this); }
        @Override protected int getVirtualViewAt(float x,float y) {
            int i=hit(x,y);
            return i<0 ? INVALID_ID : i;
        }
        @Override protected void getVisibleVirtualViews(List<Integer> ids) {
            if (photos.isEmpty() || getWidth()==0) return;
            int first=rows().hit(0,offset,cell(),header,true);
            for (int i=first;i<photos.size() && rows().y(i,cell(),header)<offset+getHeight();i++) ids.add(i);
        }
        @Override protected void onPopulateNodeForVirtualView(int i,AccessibilityNodeInfoCompat node) {
            if (i<0 || i>=photos.size()) {
                node.setContentDescription("");
                node.setBoundsInParent(new Rect());
                return;
            }
            int x=Math.round(rows().column(i)*cell()), y=Math.round(rows().y(i,cell(),header)-offset);
            int side=Math.round(cell()-gap);
            node.setBoundsInParent(new Rect(x,y,x+side,y+side));
            node.setContentDescription(photos.get(i).name+"，"+rows().groups.get(rows().groupOf(i)).title);
            node.setClassName("android.widget.ImageView");
            node.setClickable(true);
            node.setLongClickable(true);
            node.setSelected(marked.contains(i));
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
            node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK);
        }
        @Override protected boolean onPerformActionForVirtualView(int i,int action,Bundle ignored) {
            if (i<0 || i>=photos.size() || zooming) return false;
            if (action==AccessibilityNodeInfoCompat.ACTION_CLICK) {
                if (marked.isEmpty()) actions.open(photos.get(i)); else toggle(i);
            }
            else if (action==AccessibilityNodeInfoCompat.ACTION_LONG_CLICK) toggle(i);
            else return false;
            return true;
        }
    }
}