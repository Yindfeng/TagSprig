package app.tagsprig.retouch;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import app.tagsprig.R;
import app.tagsprig.media.PhotoUris;
import app.tagsprig.ui.*;
import java.io.IOException;
import java.util.concurrent.*;

/** Displays a single explicitly selected reference. No editor or queue is required. */
public final class RetouchService extends Service {
    private static final String CHANNEL = "retouch-session";
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private LinearLayout panel;
    private int latest;

    public static void show(Activity host, Uri uri) {
        if (!Settings.canDrawOverlays(host)) {
            new AlertDialog.Builder(host).setTitle("悬浮显示这张照片？")
                    .setMessage("仅悬浮参考需要「显示在其他应用上层」权限。允许后请回来长按照片，再次选择悬浮参考。")
                    .setNegativeButton("取消", null).setPositiveButton("去设置", (d,i) -> {
                        try { host.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + host.getPackageName()))); }
                        catch (ActivityNotFoundException ex) { Toast.makeText(host,"无法打开设置",Toast.LENGTH_SHORT).show(); }
                    }).show();
            return;
        }
        try { host.startForegroundService(new Intent(host,RetouchService.class).putExtra("photo",uri.toString())); }
        catch (RuntimeException ex) { Toast.makeText(host,"无法启动悬浮参考",Toast.LENGTH_SHORT).show(); }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        latest = id;
        String photo = intent == null ? null : intent.getStringExtra("photo");
        if (photo == null || !Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "悬浮参考", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this,0,new Intent(this,RetouchService.class)
                .setAction("close"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.tab_photos)
                .setContentTitle("悬浮参考").setContentText("点按关闭").setContentIntent(stop).setOngoing(true).build();
        startForeground(42,n);
        loader.execute(() -> {
            try {
                Bitmap image = PhotoUris.preview(this,Uri.parse(photo),1200);
                main.post(() -> {
                    if (latest != id) return;
                    try { display(image); } catch (RuntimeException e) { failed(id); }
                });
            } catch (IOException | RuntimeException ex) { main.post(() -> failed(id)); }
        });
        return START_NOT_STICKY;
    }

    private void failed(int id) {
        if (id != latest) return;
        Toast.makeText(this,"无法显示参考图",Toast.LENGTH_SHORT).show();
        stopSelf();
    }

    private void display(Bitmap bitmap) {
        dismiss();
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        int type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        Context context = createDisplayContext(display).createWindowContext(type,null);
        windows = context.getSystemService(WindowManager.class);
        AlbumUi ui = new AlbumUi(AlbumPalette.appearance(context));
        panel = ui.column();
        panel.setBackground(ui.bg(ui.surface,18));
        panel.setClipToOutline(true);
        ImageView image = new ImageView(context);
        image.setImageBitmap(bitmap);
        image.setContentDescription("拖动移动，点按缩放");
        panel.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        panel.addView(ui.button("关闭参考",false,this::stopSelf),-1,ui.dp(42));
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(ui.dp(180),ui.dp(230),type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = ui.dp(16);
        params.y = ui.dp(64);
        image.setOnClickListener(v -> {
            boolean small = params.width <= ui.dp(180);
            params.width = ui.dp(small ? 300 : 180);
            params.height = ui.dp(small ? 360 : 230);
            update(params);
        });
        image.setOnTouchListener(new View.OnTouchListener() {
            float x,y;
            int left,top;
            boolean moved;
            public boolean onTouch(View v,MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    left = params.x; top = params.y;
                    x = event.getRawX(); y = event.getRawY(); moved = false;
                } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx = Math.round(event.getRawX()-x), dy = Math.round(event.getRawY()-y);
                    moved |= Math.abs(dx)+Math.abs(dy) > ui.dp(6);
                    if (moved) { params.x = left+dx; params.y = top+dy; update(params); }
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP && !moved) v.performClick();
                return true;
            }
        });
        windows.addView(panel,params);
    }

    private void update(WindowManager.LayoutParams p) {
        Rect screen = windows.getCurrentWindowMetrics().getBounds();
        p.x = Math.max(0, Math.min(screen.width()-p.width,p.x));
        p.y = Math.max(0, Math.min(screen.height()-p.height,p.y));
        try { windows.updateViewLayout(panel,p); } catch (RuntimeException ex) { stopSelf(); }
    }

    private void dismiss() {
        if (panel != null && panel.isAttachedToWindow()) windows.removeView(panel);
        panel = null;
    }

    @Override public void onDestroy() {
        latest = -1;
        loader.shutdownNow();
        dismiss();
        super.onDestroy();
    }
}
