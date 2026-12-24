package app.tagsprig;

import android.app.*;
import android.graphics.Bitmap;
import android.view.*;
import android.widget.*;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.ui.AlbumUi;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Two identical, clipped viewports with shared zoom and drag. */
final class PhotoCompare {
    private final ImageView[] views = new ImageView[2];
    private float zoom = 1, dx, dy;

    PhotoCompare(Activity host, AlbumUi ui, Executor worker, Photo first, Photo second, Consumer<Photo> select) {
        Dialog dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout page = ui.column();
        page.setBackgroundResource(app.tagsprig.R.drawable.paper);
        TextView title = ui.text("双击放大 · 拖动同步查看",15,true);
        title.setGravity(Gravity.CENTER);
        AlbumUi.fit(title,12,15);
        page.addView(title,-1,ui.dp(48));
        ScaleGestureDetector pinch = new ScaleGestureDetector(host,new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                zoom = Math.max(1, Math.min(5, zoom * detector.getScaleFactor()));
                update();
                return true;
            }
        });
        GestureDetector gestures = new GestureDetector(host,new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public boolean onDoubleTap(MotionEvent event) {
                zoom = zoom > 1 ? 1 : 2.5f;
                dx = (views[0].getWidth()/2f-event.getX())*(zoom-1);
                dy = (views[0].getHeight()/2f-event.getY())*(zoom-1);
                update();
                return true;
            }
            @Override public boolean onScroll(MotionEvent down,MotionEvent now,float x,float y) {
                if (!pinch.isInProgress()) { dx -= x; dy -= y; update(); }
                return true;
            }
        });
        for (int i = 0; i < 2; i++) {
            Photo photo = i == 0 ? first : second;
            FrameLayout box = new FrameLayout(host);
            ImageView image = views[i] = new ImageView(host);
            image.setContentDescription(photo.name);
            box.addView(image,-1,-1);
            box.setOnTouchListener((v,event) -> {
                pinch.onTouchEvent(event);
                gestures.onTouchEvent(event);
                return true;
            });
            page.addView(box,new LinearLayout.LayoutParams(-1,0,1));
            page.addView(ui.button(i == 0 ? "查看上图" : "查看下图",false,() -> {
                dialog.dismiss();
                select.accept(photo);
            }),-1,ui.dp(48));
            worker.execute(() -> {
                try {
                    Bitmap bitmap = PickGroups.decode(host,photo.uri,2000);
                    host.runOnUiThread(() -> { if (dialog.isShowing()) image.setImageBitmap(bitmap); });
                } catch (IOException | RuntimeException error) {
                    host.runOnUiThread(() -> title.setText("照片读取失败"));
                }
            });
        }
        ui.gap(page,6);
        page.addView(ui.button("关闭对比",true,dialog::dismiss),-1,ui.dp(48));
        dialog.setContentView(page);
        dialog.show();
        dialog.getWindow().setLayout(-1,-1);
    }

    private void update() {
        float x = views[0].getWidth()*(zoom-1)/2, y = views[0].getHeight()*(zoom-1)/2;
        dx = Math.max(-x,Math.min(x,dx));
        dy = Math.max(-y,Math.min(y,dy));
        for (ImageView image : views) {
            image.setScaleX(zoom);
            image.setScaleY(zoom);
            image.setTranslationX(dx);
            image.setTranslationY(dy);
        }
    }
}
