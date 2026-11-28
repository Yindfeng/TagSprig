package app.tagsprig;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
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

public class RetouchService extends Service {
    static final String CHANGED = "app.tagsprig.edit.SESSION_CHANGED";
    private static final String END = "end-session", CHANNEL = "retouch-session";
    static boolean active;
    private Context windowContext;
    private WindowManager windows;
    private AlbumUi ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService load = Executors.newSingleThreadExecutor();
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

    @Override public void onCreate() {
        super.onCreate();
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        windowContext = createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        windows = windowContext.getSystemService(WindowManager.class);
        ui = new AlbumUi(windowContext);
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null || END.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (active) return START_NOT_STICKY;
        try {
            foreground();
            reference = i.getData();
            batch = i.getParcelableArrayListExtra("batch");
            if (!Settings.canDrawOverlays(this) || !RetouchImages.validBatch(batch, reference)) {
                stopSelf(); return START_NOT_STICKY;
            }
            buildWindows();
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
        sample.setBackground(ui.bg(ui.ink, 10));
        sample.setClipToOutline(true);
        sample.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sampleBox = box(ui.dp(112), ui.dp(112));
        sampleBox.x = ui.dp(12);
        sampleBox.y = ui.dp(70);
        installGestures();

        handle = ui.button("‹", true, this::toggleDrawer);
        handle.setTextSize(21);
        handle.setPadding(0,0,0,0);
        handle.setContentDescription("展开待修队列");
        edgeBox = box(ui.dp(30), ui.dp(54));
        edgeBox.y = area().height() / 2;
        drawerBox = box(Math.min(ui.dp(330), area().width()), -2);

        drawer = ui.column();
        drawer.setBackground(ui.bg(ui.paper, 16));
        int pad = ui.dp(12);
        drawer.setPadding(pad, pad, pad, pad);
        LinearLayout title = new LinearLayout(windowContext);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(ui.text("待修队列 · " + batch.size(), 17, true), new LinearLayout.LayoutParams(0, -2, 1));
        Button close = ui.button("收起", false, this::toggleDrawer);
        title.addView(close, -2, ui.dp(42));
        drawer.addView(title);
        ui.gap(drawer, 7);
        rail = new HorizontalScrollView(windowContext);
        tiles = new LinearLayout(windowContext);
        rail.addView(tiles);
        drawer.addView(rail, -1, ui.dp(96));
        for (int n = 0; n < batch.size(); n++) addTile(n);
        feedback = ui.button(editorCaption(), false, () -> showEditors(selected < 0 ? 0 : selected, false));
        drawer.addView(feedback, -1, ui.dp(42));
        picker = new ScrollView(windowContext);
        picker.setVisibility(View.GONE);
        drawer.addView(picker, -1, ui.dp(144));
        ui.gap(drawer, 6);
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
        thumb.setBackground(ui.bg(ui.pale, 7));
        thumb.setClipToOutline(true);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(thumb, ui.dp(76), ui.dp(59));
        TextView name = ui.text("待修 " + (n + 1), 11, false);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        tile.addView(name, ui.dp(76), -2);
        tile.setContentDescription("选择待修图 " + (n + 1));
        tile.setEnabled(false);
        tile.setOnClickListener(v -> choose(n));
        tiles.addView(tile);
    }

    private void loadImages() {
        load.execute(() -> {
            try {
                Bitmap image = RetouchImages.preview(this, reference, 900);
                main.post(() -> {
                    if (!active) return;
                    sample.setImageBitmap(image);
                    ratio = Math.max(.45f, Math.min(2.2f, image.getWidth() / (float) image.getHeight()));
                    resize(sampleBox.width);
                });
            } catch (Exception e) {
                main.post(() -> { if (active) { toast("参考图无法读取，请重新选择"); stopSelf(); } });
                return;
            }
            for (int n = 0; n < batch.size() && !Thread.currentThread().isInterrupted(); n++) {
                final int index = n;
                Uri uri = batch.get(n);
                String name = RetouchImages.name(getContentResolver(), uri, "待修图 " + (n + 1));
                Bitmap bmp = null;
                try { bmp = RetouchImages.preview(this, uri, 240); }
                catch (Exception ignored) { }
                final Bitmap thumb = bmp;
                main.post(() -> {
                    if (!active) return;
                    LinearLayout tile = (LinearLayout) tiles.getChildAt(index);
                    ((ImageView)tile.getChildAt(0)).setImageBitmap(thumb);
                    ((TextView)tile.getChildAt(1)).setText(thumb == null ? "无法读取" : name);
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
            v.setBackground(ui.bg(n == selected ? ui.pale : ui.paper, 10));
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
        LinearLayout options = ui.column();
        for (PhotoEditor editor : compatible) {
            options.addView(ui.button(editor.label, false, () -> {
                if (send && !launch(editor, uri, mime)) return;
                prefs.edit().putString("route", editor.key()).putString("label", editor.label).apply();
                feedback.setText(editorCaption());
                hidePicker();
            }), -1, ui.dp(44));
        }
        picker.removeAllViews();
        picker.addView(options);
        rail.setVisibility(View.GONE);
        picker.setVisibility(View.VISIBLE);
        feedback.setText("返回待修队列");
        feedback.setOnClickListener(v -> hidePicker());
    }

    private void hidePicker() {
        picker.setVisibility(View.GONE);
        rail.setVisibility(View.VISIBLE);
        feedback.setText(editorCaption());
        feedback.setOnClickListener(v -> showEditors(selected < 0 ? 0 : selected, false));
    }

    private boolean launch(PhotoEditor editor, Uri uri, String mime) {
        try {
            startActivity(editor.open(uri, mime));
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

    private void positionWindows() {
        Rect r = area();
        sampleBox.x = Math.max(0, Math.min(sampleBox.x, r.width() - sampleBox.width));
        sampleBox.y = Math.max(0, Math.min(sampleBox.y, r.height() - sampleBox.height));
        edgeBox.x = Math.max(0, r.width() - edgeBox.width);
        edgeBox.y = Math.min(r.height() - edgeBox.height, r.height() / 2);
        drawerBox.width = Math.min(ui.dp(330), r.width());
        drawerBox.x = r.width() - drawerBox.width;
        drawerBox.y = Math.max(0, Math.min(edgeBox.y - ui.dp(100), r.height() - ui.dp(260)));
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
        active = false;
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
