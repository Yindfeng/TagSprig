package app.tagsprig.retouch;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import app.tagsprig.R;
import app.tagsprig.media.PhotoUris;
import app.tagsprig.ui.AlbumPalette;
import app.tagsprig.ui.AlbumUi;

public class RetouchService extends Service {
    static final String CHANGED = "app.tagsprig.edit.SESSION_CHANGED";
    private static final String END = "end-session", CHANNEL = "retouch-session";
    static boolean active;
    private Context windowContext;
    private WindowManager windows;
    private AlbumUi ui;
    private final SharedPreferences.OnSharedPreferenceChangeListener paletteListener = (prefs, key) -> {
        if (AlbumPalette.KEY.equals(key) || AlbumPalette.DARK.equals(key)) refreshPalette();
    };
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService load = Executors.newSingleThreadExecutor();
    static String sessionId;
    static Uri currentReference;
    private static List<Uri> sessionBatch = Collections.emptyList();
    static ArrayList<Uri> currentBatch() { return new ArrayList<>(sessionBatch); }
    static final String REPLACE_REFERENCE = "app.tagsprig.edit.REPLACE_REFERENCE";
    private int referenceRequest;
    private boolean destroyed;
    private Uri reference;
    private ArrayList<Uri> batch;
    private final Map<String, Set<Uri>> delivered = new HashMap<>();
    private ImageView sample;
    private Button handle, visibility;
    private LinearLayout drawer, tiles;
    private HorizontalScrollView rail;
    private TextView feedback;
    private ScrollView picker;
    private WindowManager.LayoutParams sampleBox, edgeBox, drawerBox;
    private int selected = -1, scrollX;
    private boolean hidden, expanded;
    private float ratio = 1f;
    private boolean dockLeft;
    private float dockHeight;

    @Override public void onCreate() {
        super.onCreate();
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        windowContext = createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        windows = windowContext.getSystemService(WindowManager.class);
        ui = new AlbumUi(AlbumPalette.appearance(windowContext));
        AlbumPalette.preferences(this).registerOnSharedPreferenceChangeListener(paletteListener);
        SharedPreferences dock = getSharedPreferences("queue-dock", MODE_PRIVATE);
        dockLeft = dock.getBoolean("left", false);
        dockHeight = dock.getFloat("height", .5f);
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null || END.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (REPLACE_REFERENCE.equals(i.getAction())) {
            if (!active) stopSelf();
            else if (sessionId.equals(i.getStringExtra("session"))) replaceReference(i.getData());
            return START_NOT_STICKY;
        }
        if (active) return START_NOT_STICKY;
        try {
            foreground();
            reference = i.getData();
            batch = i.getParcelableArrayListExtra("batch");
            if (!Settings.canDrawOverlays(this) || !RetouchSelection.validBatch(batch, reference)) {
                stopSelf(); return START_NOT_STICKY;
            }
            buildWindows();
            sessionId = UUID.randomUUID().toString();
            currentReference = reference;
            sessionBatch = batch;
            active = true;
            notifyActivity();
            loadImages();
        } catch (RuntimeException ex) {
            toast("无法显示悬浮窗，请检查系统权限");
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void foreground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "修图会话", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 71, new Intent(this, RetouchService.class).setAction(END),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.tab_photos)
                .setContentTitle("TagSprig · 修图会话").setContentText("点边缘把手选图或结束会话")
                .setOngoing(true).addAction(new Notification.Action.Builder(null, "结束会话", stop).build()).build();
        startForeground(71, n);
    }

    private Rect area() {
        WindowMetrics metrics = windows.getCurrentWindowMetrics();
        Rect r = metrics.getBounds();
        android.graphics.Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        return new Rect(0, 0, Math.max(1, r.width() - bars.left - bars.right), Math.max(1, r.height() - bars.top - bars.bottom));
    }

    private WindowManager.LayoutParams box(int width, int height) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        return p;
    }

    private void buildWindows() {
        sample = new ImageView(windowContext);
        sample.setContentDescription("固定参考图，拖动可移动，双指或双击缩放");
        sample.setBackground(ui.bg(ui.ink, 15));
        sample.setClipToOutline(true);
        sample.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sampleBox = box(ui.dp(112), ui.dp(112));
        sampleBox.x = ui.dp(12);
        sampleBox.y = ui.dp(70);
        installGestures();

        handle = ui.button("‹", true, this::toggleDrawer);
        handle.setTextSize(21);
        handle.setPadding(0,0,0,0);
        handle.setContentDescription("展开待修队列，拖动可调整位置");
        installDockDrag(handle, false);
        edgeBox = box(ui.dp(30), ui.dp(54));
        edgeBox.y = area().height() / 2;
        drawerBox = box(Math.min(ui.dp(330), area().width()), -2);

        drawer = ui.column();
        GradientDrawable panel = ui.bg(ui.surface, 25);
        panel.setStroke(ui.dp(1), ui.divider);
        drawer.setBackground(panel);
        int pad = ui.dp(14);
        drawer.setPadding(pad, pad, pad, pad);
        LinearLayout title = new LinearLayout(windowContext);
        title.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = ui.text("待修队列 · " + batch.size(), 17, true);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_drag_queue, 0, 0, 0);
        heading.setCompoundDrawablePadding(ui.dp(4));
        heading.setContentDescription("待修队列，拖动标题可移动抽屉");
        title.addView(heading, new LinearLayout.LayoutParams(0, ui.dp(42), 1));
        installDockDrag(heading, true);
        Button change = ui.button("换参考图", false, () -> {
            toggleDrawer();
            ReferencePickerActivity.open(this);
        });
        change.setBackground(null);
        change.setTextColor(ui.accent);
        change.setContentDescription("更换参考图");
        title.addView(change, -2, ui.dp(42));
        ui.gap(title, 5);
        Button close = ui.button("×", false, this::toggleDrawer);
        close.setTextSize(22);
        close.setContentDescription("收起待修队列");
        title.addView(close, ui.dp(42), ui.dp(42));
        drawer.addView(title);
        ui.gap(drawer, 10);
        rail = new HorizontalScrollView(windowContext);
        tiles = new LinearLayout(windowContext);
        rail.addView(tiles);
        drawer.addView(rail, -1, ui.dp(100));
        for (int n = 0; n < batch.size(); n++) addTile(n);
        feedback = ui.button(editorCaption(), false, () -> showEditors(selected < 0 ? 0 : selected, false));
        feedback.setBackground(ui.bg(ui.paper, 16));
        drawer.addView(feedback, -1, ui.dp(44));
        picker = new ScrollView(windowContext);
        picker.setVisibility(View.GONE);
        drawer.addView(picker, -1, Math.min(ui.dp(183), area().height() / 3));
        ui.gap(drawer, 12);
        LinearLayout actions = new LinearLayout(windowContext);
        visibility = ui.button("隐藏参考图", false, this::toggleSample);
        actions.addView(visibility, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        ui.gap(actions, 7);
        Button end = ui.button("结束会话", true, this::stopSelf);
        actions.addView(end, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        drawer.addView(actions);
        positionWindows();
        windows.addView(sample, sampleBox);
        windows.addView(handle, edgeBox);
    }

    private void addTile(int n) {
        LinearLayout tile = ui.column();
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        ImageView thumb = new ImageView(windowContext);
        thumb.setBackground(ui.bg(ui.pale, 13));
        thumb.setClipToOutline(true);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(thumb, ui.dp(90), ui.dp(78));
        TextView name = ui.text("待修 " + (n + 1), 11, false);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        name.setVisibility(View.GONE);
        tile.addView(name, ui.dp(90), -2);
        tile.setContentDescription("选择待修图 " + (n + 1));
        tile.setEnabled(false);
        tile.setOnClickListener(v -> choose(n));
        tiles.addView(tile);
    }

    private void displayReference(Bitmap image) {
        sample.setImageBitmap(image);
        ratio = Math.max(.45f, Math.min(2.2f, image.getWidth() / (float) image.getHeight()));
        resize(sampleBox.width);
    }

    private void replaceReference(Uri next) {
        if (next == null || !"content".equals(next.getScheme())) return;
        int request = ++referenceRequest;
        if (batch.contains(next)) { toast("这张照片已在待修队列中，请选另一张参考图"); return; }
        if (next.equals(reference)) return;
        load.execute(() -> {
            try {
                Bitmap image = PhotoUris.preview(this, next, 900);
                main.post(() -> {
                    if (destroyed || request != referenceRequest) return;
                    reference = next;
                    currentReference = next;
                    displayReference(image);
                    RetouchSelection.remember(this, reference, batch);
                    notifyActivity();
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (!destroyed && request == referenceRequest) toast("这张照片无法读取，已保留原参考图");
                });
            }
        });
    }

    private void loadImages() {
        load.execute(() -> {
            try {
                Bitmap image = PhotoUris.preview(this, reference, 900);
                main.post(() -> {
                    if (!destroyed) displayReference(image);
                });
            } catch (Exception e) {
                main.post(() -> { if (!destroyed) { toast("参考图无法读取，请重新选择"); stopSelf(); } });
                return;
            }
            for (int n = 0; n < batch.size() && !Thread.currentThread().isInterrupted(); n++) {
                final int index = n;
                Uri uri = batch.get(n);
                String name = PhotoUris.name(getContentResolver(), uri, "待修图 " + (n + 1));
                Bitmap bmp = null;
                try { bmp = PhotoUris.preview(this, uri, 240); }
                catch (Exception ignored) { }
                final Bitmap thumb = bmp;
                main.post(() -> {
                    if (destroyed) return;
                    LinearLayout tile = (LinearLayout) tiles.getChildAt(index);
                    ((ImageView)tile.getChildAt(0)).setImageBitmap(thumb);
                    tile.setContentDescription("待修图 " + (index + 1) + "，" + name);
                    if (thumb == null) {
                        tile.getChildAt(0).setVisibility(View.GONE);
                        ((TextView) tile.getChildAt(1)).setText("无法读取");
                        tile.getChildAt(1).setVisibility(View.VISIBLE);
                    }
                    tile.setEnabled(thumb != null);
                });
            }
        });
    }

    private void choose(int index) {

        selected = index;
        for (int n = 0; n < tiles.getChildCount(); n++) {
            View v = tiles.getChildAt(n);
            v.setSelected(n == selected);
            v.setBackground(ui.bg(n == selected ? ui.accent : ui.surface, 16));
        }
        showEditors(index, true);
    }

    private String editorCaption() {
        return getSharedPreferences("photo-editor", MODE_PRIVATE).getString("label", "选择修图应用") + "  ⌄";
    }

    private void showEditors(int index, boolean send) {
        Uri uri = batch.get(index);
        String mime;
        List<PhotoEditor> compatible;
        try {
            mime = PhotoEditor.imageType(this, uri);
            compatible = PhotoEditor.available(this, uri, mime);
        } catch (RuntimeException e) { toast("无法读取这张图片"); return; }
        if (compatible.isEmpty()) { toast("没有可接收此格式的应用"); return; }
        SharedPreferences prefs = getSharedPreferences("photo-editor", MODE_PRIVATE);
        if (send) for (PhotoEditor editor : compatible) {
            if (editor.key().equals(prefs.getString("route", "")) && launch(editor, uri, mime)) return;
        }
        PhotoEditor.rank(compatible, prefs);
        List<PhotoEditor> first = PhotoEditor.shortlist(compatible);
        LinearLayout options = ui.column();
        for (PhotoEditor editor : first) addEditorOption(options, editor, uri, mime, send, prefs);
        if (first.size() < compatible.size()) {
            Button more = ui.button("更多应用与入口", false, () -> {
                options.removeViewAt(options.getChildCount() - 1);
                for (PhotoEditor editor : compatible) {
                    if (!first.contains(editor)) addEditorOption(options, editor, uri, mime, send, prefs);
                }
                picker.post(() -> picker.smoothScrollTo(0, options.getChildAt(first.size()).getTop()));
            });
            options.addView(more, -1, ui.dp(44));
        }
        picker.removeAllViews();
        picker.addView(options);
        picker.scrollTo(0, 0);
        rail.setVisibility(View.GONE);
        picker.setVisibility(View.VISIBLE);
        feedback.setText("返回待修队列");
        feedback.setOnClickListener(v -> hidePicker());
        refreshDock();
    }

    private void addEditorOption(LinearLayout options, PhotoEditor editor, Uri uri, String mime,
                                 boolean send, SharedPreferences prefs) {
        Button button = ui.button(editor.label, false, () -> {
            if (send && !launch(editor, uri, mime)) return;
            prefs.edit().putString("route", editor.key()).putString("label", editor.label).apply();
            hidePicker();
        });
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, ui.dp(42));
        row.bottomMargin = ui.dp(3);
        options.addView(button, row);
    }

    private void hidePicker() {
        picker.setVisibility(View.GONE);
        rail.setVisibility(View.VISIBLE);
        feedback.setText(editorCaption());
        feedback.setOnClickListener(v -> showEditors(selected < 0 ? 0 : selected, false));
        refreshDock();
    }

    private boolean launch(PhotoEditor editor, Uri uri, String mime) {
        try {
            startActivity(editor.open(uri, mime));
            editor.recordLaunch(getSharedPreferences("photo-editor", MODE_PRIVATE));
            delivered.computeIfAbsent(editor.component.getPackageName(), k -> new HashSet<>()).add(uri);
            hidePicker();
            if (expanded) toggleDrawer();
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("此入口无法接收图片，可选择其他应用或入口"); return false;
        }
    }

    private void toggleDrawer() {
        if (expanded) {
            scrollX = rail.getScrollX();
            remove(drawer);
            windows.addView(handle, edgeBox);
        } else {
            remove(handle);
            positionWindows();
            windows.addView(drawer, drawerBox);
            rail.post(() -> rail.scrollTo(scrollX, 0));
        }
        expanded = !expanded;
    }

    private void refreshPalette() {
        AlbumUi previous = ui;
        ui = new AlbumUi(AlbumPalette.appearance(windowContext));
        recolorOverlay(sample, previous);
        recolorOverlay(handle, previous);
        recolorOverlay(drawer, previous);
    }

    // Update existing surfaces so dragging, thumbnail scrolling and editor selection stay intact.
    private void recolorOverlay(View view, AlbumUi previous) {
        if (view == null) return;
        if (view.getBackground() instanceof GradientDrawable) {
            android.graphics.drawable.GradientDrawable background =
                    (android.graphics.drawable.GradientDrawable) view.getBackground();
            if (background.getColor() != null) {
                int color = background.getColor().getDefaultColor();
                background.setColor(updatedColor(color, previous));
                if (view == drawer) background.setStroke(ui.dp(1), ui.divider);
            }
        }
        if (view instanceof TextView) {
            TextView label = (TextView) view;
            label.setTextColor(updatedColor(label.getCurrentTextColor(), previous));
            for (android.graphics.drawable.Drawable icon : label.getCompoundDrawables()) {
                if (icon != null) icon.mutate().setTint(ui.muted);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) recolorOverlay(group.getChildAt(i), previous);
        }
    }

    private int updatedColor(int old, AlbumUi previous) {
        if (old == previous.accent) return ui.accent;
        if (old == previous.pale) return ui.pale;
        if (old == previous.muted) return ui.muted;
        if (old == previous.ink) return ui.ink;
        if (old == previous.paper) return ui.paper;
        if (old == previous.surface) return ui.surface;
        return old;
    }

    private void toggleSample() {
        hidden = !hidden;
        sample.setVisibility(hidden ? View.GONE : View.VISIBLE);
        visibility.setText(hidden ? "显示参考图" : "隐藏参考图");
    }

    private void installGestures() {
        ScaleGestureDetector pinch = new ScaleGestureDetector(windowContext, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector s) { resize(Math.round(sampleBox.width * s.getScaleFactor())); return true; }
        });
        pinch.setQuickScaleEnabled(false);
        GestureDetector taps = new GestureDetector(windowContext, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                resize(sampleBox.width < ui.dp(155) ? ui.dp(190) : ui.dp(105));
                return true;
            }
        });
        sample.setOnTouchListener(new View.OnTouchListener() {
            float rawX, rawY;
            boolean multi;
            @Override public boolean onTouch(View v, MotionEvent e) {
                pinch.onTouchEvent(e);
                taps.onTouchEvent(e);
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) multi = false;
                if (e.getPointerCount() > 1) multi = true;
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !multi) {
                    sampleBox.x += Math.round(e.getRawX() - rawX);
                    sampleBox.y += Math.round(e.getRawY() - rawY);
                    positionWindows();
                    windows.updateViewLayout(sample, sampleBox);
                }
                rawX = e.getRawX();
                rawY = e.getRawY();
                return true;
            }
        });
    }

    private void resize(int width) {
        Rect r = area();
        int max = Math.min(Math.min(ui.dp(248), r.width()), (int)(r.height() * .7f * ratio));
        sampleBox.width = Math.min(max, Math.max(ui.dp(72), width));
        sampleBox.height = Math.max(1, Math.round(sampleBox.width / ratio));
        positionWindows();
        if (sample.isAttachedToWindow()) windows.updateViewLayout(sample, sampleBox);
    }

    private void installDockDrag(View grip, boolean panel) {
        // The handle shares the screen edge with Android's back gesture.
        grip.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) ->
                v.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, r - l, b - t))));
        int slop = ViewConfiguration.get(windowContext).getScaledTouchSlop();
        grip.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int originX, originY;
            boolean dragging;

            @Override public boolean onTouch(View view, MotionEvent e) {
                WindowManager.LayoutParams box = panel ? drawerBox : edgeBox;
                View moving = panel ? drawer : handle;
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        originX = box.x;
                        originY = box.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!dragging && Math.hypot(dx, dy) <= slop) return true;
                        dragging = true;
                        Rect bounds = area();
                        box.x = clamp(originX + Math.round(dx), bounds.width() - moving.getWidth());
                        box.y = clamp(originY + Math.round(dy), bounds.height() - moving.getHeight());
                        windows.updateViewLayout(moving, box);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) {
                            if (!panel) view.performClick();
                            return true;
                        }
                        Rect available = area();
                        dockLeft = box.x + moving.getWidth() / 2f < available.width() / 2f;
                        int travel = available.height() - moving.getHeight();
                        if (travel > 0) dockHeight = clamp(box.y, travel) / (float) travel;
                        getSharedPreferences("queue-dock", MODE_PRIVATE).edit()
                                .putBoolean("left", dockLeft).putFloat("height", dockHeight).apply();
                        refreshDock();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        refreshDock();
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }

    private void refreshDock() {
        positionWindows();
        if (drawer.isAttachedToWindow()) windows.updateViewLayout(drawer, drawerBox);
        if (handle.isAttachedToWindow()) windows.updateViewLayout(handle, edgeBox);
    }

    private void positionWindows() {
        Rect r = area();
        sampleBox.x = clamp(sampleBox.x, r.width() - sampleBox.width);
        sampleBox.y = clamp(sampleBox.y, r.height() - sampleBox.height);
        edgeBox.x = dockLeft ? 0 : Math.max(0, r.width() - edgeBox.width);
        edgeBox.y = Math.round(dockHeight * Math.max(0, r.height() - edgeBox.height));
        handle.setText(dockLeft ? "›" : "‹");
        drawerBox.width = Math.min(ui.dp(330), r.width());
        drawer.measure(View.MeasureSpec.makeMeasureSpec(drawerBox.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        drawerBox.x = dockLeft ? 0 : r.width() - drawerBox.width;
        drawerBox.y = Math.round(dockHeight * Math.max(0, r.height() - drawer.getMeasuredHeight()));
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (!active) return;
        resize(sampleBox.width);
        if (expanded) windows.updateViewLayout(drawer, drawerBox);
        else windows.updateViewLayout(handle, edgeBox);
    }

    private void remove(View v) { if (v != null && v.isAttachedToWindow()) windows.removeViewImmediate(v); }
    private void notifyActivity() { sendBroadcast(new Intent(CHANGED).setPackage(getPackageName())); }
    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    @Override public void onDestroy() {
        AlbumPalette.preferences(this).unregisterOnSharedPreferenceChangeListener(paletteListener);
        destroyed = true;
        active = false;
        sessionId = null;
        currentReference = null;
        sessionBatch = Collections.emptyList();
        load.shutdownNow();
        main.removeCallbacksAndMessages(null);
        remove(drawer);
        remove(handle);
        remove(sample);
        delivered.forEach((pkg, uris) -> { for (Uri uri : uris) revokeUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); });
        stopForeground(STOP_FOREGROUND_REMOVE);
        notifyActivity();
        super.onDestroy();
    }
}
