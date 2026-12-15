package app.tagsprig;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia;
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ViewPort;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RetakeActivity extends ComponentActivity {
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new PickVisualMedia(), this::picked);
    private final ActivityResultLauncher<String> permission =
            registerForActivityResult(new RequestPermission(), granted -> {
                if (granted) startPreview();
                else showMessage("需要相机权限才能重拍", "允许使用相机", this::requestCamera);
            });

    private final CancellationSignal cancel = new CancellationSignal();
    private AlbumUi ui;
    private RetakeFrame frame;
    private LinearLayout controls, shooting, comparison, message;
    private LinearLayout opacityRow, times;
    private TextView title, tip, percentage, oldTime, newTime, matchStatus;
    private Button chooseOld;
    private long shutterTime;
    private boolean suggested;
    private Button retry;
    private ImageButton change, shutter, toggle;
    private SeekBar opacity;
    private Uri oldPhoto, newPhoto;
    private boolean hidden, busy;
    private ProcessCameraProvider provider;
    private Camera camera;
    private Preview preview;
    private ImageCapture capture;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new AlbumUi(this);
        buildScreen();
        frame.preview.getPreviewStreamState().observe(this, stream -> updateShutter());
        if (state != null) {
            oldPhoto = state.getParcelable("old");
            newPhoto = state.getParcelable("new");
            hidden = state.getBoolean("hidden");
            suggested = state.getBoolean("suggested");
            shutterTime = state.getLong("time");
            opacity.setProgress(state.getInt("opacity", 45));
        }
        int position = state == null ? 50 : state.getInt("divider", 50);
        if (newPhoto != null) loadComparison(newPhoto, position);
        else if (oldPhoto != null) loadReference(oldPhoto);
        else requestCamera();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putParcelable("old", oldPhoto);
        state.putParcelable("new", newPhoto);
        state.putBoolean("hidden", hidden);
        state.putBoolean("suggested", suggested);
        state.putLong("time", shutterTime);
        state.putInt("opacity", opacity.getProgress());
        state.putInt("divider", frame.position());
    }

    private ImageButton icon(String name, int drawable, Runnable action) {
        ImageButton button = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
        button.setPadding(0, 0, 0, 0);
        button.setContentDescription(name);
        button.setTooltipText(name);
        button.setImageResource(drawable);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private Button actionButton(String text, Runnable action) {
        Button button = ui.button(text, true, action);
        button.setBackground(ui.bg(Color.WHITE, 26));
        button.setTextColor(Color.BLACK);
        return button;
    }

    private TextView caption(String text) {
        TextView label = ui.text(text, 14, false);
        label.setTextColor(Color.WHITE);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    private TextView timeLabel(int side) {
        TextView label = caption("");
        label.setGravity(Gravity.CENTER_VERTICAL | side);
        label.setPadding(ui.dp(2), 0, ui.dp(2), 0);
        label.setMaxLines(2);
        label.setAutoSizeTextTypeUniformWithConfiguration(ui.dp(9), ui.dp(14), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
        times.addView(label, new LinearLayout.LayoutParams(0, -1, 1));
        return label;
    }

    private void buildScreen() {
        getWindow().setDecorFitsSystemWindows(false);
        LinearLayout root = ui.column();
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int pad = ui.dp(8);
            v.setPadding(bars.left + pad, bars.top + ui.dp(8), bars.right + pad, bars.bottom + ui.dp(10));
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(icon("返回", R.drawable.retake_back, this::finish), ui.dp(48), ui.dp(48));
        title = ui.text("旧照重拍", 17, true);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        times = new LinearLayout(this);
        times.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        oldTime = timeLabel(Gravity.START);
        newTime = timeLabel(Gravity.END);
        header.addView(times, new LinearLayout.LayoutParams(0, -1, 1));
        change = icon("换旧照", R.drawable.retake_photos, this::selectPhoto);
        header.addView(change, ui.dp(48), ui.dp(48));
        root.addView(header, -1, ui.dp(54));

        FrameLayout stage = new FrameLayout(this);
        frame = new RetakeFrame(this);
        stage.addView(frame, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        message = ui.column();
        message.setGravity(Gravity.CENTER);
        tip = ui.text("", 17, false);
        tip.setTextColor(Color.WHITE);
        tip.setGravity(Gravity.CENTER);
        message.addView(tip);
        ui.gap(message, 16);
        retry = actionButton("", this::selectPhoto);
        message.addView(retry, ui.dp(156), ui.dp(48));
        stage.addView(message);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        controls = ui.column();
        controls.setGravity(Gravity.CENTER);
        root.addView(controls, -1, ui.dp(156));
        shooting = ui.column();
        shooting.setGravity(Gravity.CENTER);
        controls.addView(shooting, -1, -2);
        LinearLayout row = opacityRow = new LinearLayout(this);
        row.setPadding(ui.dp(12), 0, ui.dp(4), 0);
        row.setGravity(Gravity.CENTER_VERTICAL);
        percentage = ui.text("", 14, false);
        percentage.setTextColor(Color.WHITE);
        row.addView(percentage, ui.dp(82), -2);
        opacity = new SeekBar(this);
        opacity.setContentDescription("旧照透明度");
        opacity.setProgress(45);
        opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) {
                    hidden = false;
                    updateOpacity();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        row.addView(opacity, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        toggle = icon("隐藏旧照", R.drawable.retake_eye, () -> {
            hidden = !hidden;
            if (!hidden && opacity.getProgress() == 0) opacity.setProgress(45);
            updateOpacity();
        });
        row.addView(toggle, ui.dp(48), ui.dp(48));
        shooting.addView(row, -1, ui.dp(52));
        ui.gap(shooting, 12);
        shutter = icon("拍照", 0, this::takePhoto);
        shutter.setBackgroundResource(R.drawable.retake_shutter);
        shooting.addView(shutter, ui.dp(76), ui.dp(76));

        comparison = ui.column();
        comparison.setGravity(Gravity.CENTER);
        controls.addView(comparison, -1, -2);
        matchStatus = caption("");
        comparison.addView(matchStatus, -1, ui.dp(44));
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        chooseOld = actionButton("手选旧照", this::selectPhoto);
        actions.addView(chooseOld, ui.dp(128), ui.dp(50));
        Button again = actionButton("再拍一张", () -> {
            if (suggested) {
                suggested = false;
                oldPhoto = null;
                frame.setOriginal(null);
            }
            requestCamera();
        });
        actions.addView(again, ui.dp(128), ui.dp(50));
        comparison.addView(actions);
        chooseOld.setBackground(ui.bg(0xff333438, 26));
        chooseOld.setTextColor(Color.WHITE);
        ((LinearLayout.LayoutParams) chooseOld.getLayoutParams()).rightMargin = ui.dp(10);
        setContentView(root);
        showMessage("", "选择旧照", this::selectPhoto);
    }

    private void showMessage(String text, String action, Runnable callback) {
        if (isFinishing() || isDestroyed()) return;
        stopPreview();
        title.setVisibility(View.VISIBLE);
        title.setText("旧照重拍");
        change.setVisibility(View.INVISIBLE);
        frame.setVisibility(View.INVISIBLE);
        times.setVisibility(View.GONE);
        controls.setVisibility(View.GONE);
        message.setVisibility(View.VISIBLE);
        tip.setText(text);
        retry.setText(action);
        retry.setOnClickListener(callback == null ? null : v -> callback.run());
        retry.setVisibility(action.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void selectPhoto() {
        picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(PickVisualMedia.ImageOnly.INSTANCE).build());
    }

    private void picked(Uri selected) {
        if (selected == null) return;
        hidden = false;
        suggested = false;
        oldPhoto = selected;
        if (newPhoto == null) loadReference(selected);
        else loadComparison(newPhoto, 50);
    }

    private void loadReference(Uri selected) {
        showMessage("正在打开照片…", "", null);
        decoder.execute(() -> {
            try {
                Bitmap old = RetouchImages.preview(this, selected, 2048);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    frame.setOriginal(old);
                    requestCamera();
                });
            } catch (Exception e) {
                runOnUiThread(() -> showMessage("无法读取这张旧照", "重新选择", this::selectPhoto));
            }
        });
    }

    private boolean canMatch() {
        String images = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        return checkSelfPermission(images) == PackageManager.PERMISSION_GRANTED ||
                (Build.VERSION.SDK_INT >= 34 && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                        == PackageManager.PERMISSION_GRANTED);
    }

    private void requestCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startPreview();
        } else {
            permission.launch(Manifest.permission.CAMERA);
        }
    }

    private void showFrame(String heading) {
        message.setVisibility(View.GONE);
        frame.setVisibility(View.VISIBLE);
        title.setText(heading);
        change.setVisibility(View.VISIBLE);
        change.setEnabled(true);
        shooting.setVisibility(newPhoto == null ? View.VISIBLE : View.GONE);
        comparison.setVisibility(newPhoto == null ? View.GONE : View.VISIBLE);
        // Swap only the header content so the photo stays fixed at the moment of capture.
        boolean pair = newPhoto != null && oldPhoto != null;
        times.setVisibility(pair ? View.VISIBLE : View.GONE);
        title.setVisibility(pair ? View.GONE : View.VISIBLE);
        controls.setVisibility(View.VISIBLE);
    }

    private void startPreview() {
        newPhoto = null;
        busy = false;
        showFrame("旧照重拍");
        opacityRow.setVisibility(oldPhoto == null ? View.INVISIBLE : View.VISIBLE);
        updateOpacity();
        updateShutter();
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (isFinishing() || isDestroyed()) return;
            try {
                provider = future.get();
                frame.preview.post(this::bindCamera);
            } catch (Exception failure) {
                cameraUnavailable();
            }
        }, getMainExecutor());
    }

    private void updateOpacity() {
        int strength = hidden ? 0 : opacity.getProgress();
        frame.preview(strength);
        percentage.setText(String.format(java.util.Locale.ROOT, "旧照 %d%%", strength));
        hidden = strength == 0;
        toggle.setImageResource(hidden ? R.drawable.retake_hidden : R.drawable.retake_eye);
        toggle.setContentDescription(hidden ? "显示旧照" : "隐藏旧照");
        toggle.setTooltipText(toggle.getContentDescription());
        opacity.setAlpha(hidden ? .5f : 1f);
    }

    private void bindCamera() {
        if (isDestroyed() || isFinishing() || frame.getVisibility() != View.VISIBLE || newPhoto != null) return;
        ViewPort viewport = frame.preview.getViewPort();
        if (viewport == null) { cameraUnavailable(); return; }
        int rotation = frame.preview.getDisplay().getRotation();
        preview = new Preview.Builder().setTargetRotation(rotation).build();
        preview.setSurfaceProvider(frame.preview.getSurfaceProvider());
        capture = new ImageCapture.Builder().setTargetRotation(rotation)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build();
        // A shared sensor crop keeps the JPEG aligned with the PreviewView.
        UseCaseGroup group = new UseCaseGroup.Builder().setViewPort(viewport)
                .addUseCase(preview).addUseCase(capture).build();
        try {
            camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group);
            camera.getCameraInfo().getCameraState().observe(this, state -> {
                if (state.getError() != null && state.getType() != CameraState.Type.OPEN) {
                    cameraUnavailable();
                }
            });
            updateShutter();
        } catch (RuntimeException failure) {
            cameraUnavailable();
        }
    }

    private void cameraUnavailable() {
        showMessage("暂时无法使用后置相机", "重试", this::requestCamera);
    }

    private void updateShutter() {
        boolean ready = capture != null && !busy &&
                frame.preview.getPreviewStreamState().getValue() == PreviewView.StreamState.STREAMING;
        shutter.setEnabled(ready);
        shutter.setAlpha(ready ? 1f : .5f);
        shutter.setContentDescription(busy ? "正在保存" : ready ? "拍照" : "正在取景");
    }

    private void takePhoto() {
        if (busy || capture == null) return;
        busy = true;
        change.setEnabled(false);
        shutterTime = System.currentTimeMillis();
        updateShutter();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "TagSprig_" + shutterTime + ".jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/TagSprig");
        ImageCapture.OutputFileOptions output = new ImageCapture.OutputFileOptions.Builder(
                getContentResolver(), MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build();
        capture.takePicture(output, getMainExecutor(), new ImageCapture.OnImageSavedCallback() {
            @Override public void onImageSaved(ImageCapture.OutputFileResults result) {
                if (isFinishing() || isDestroyed()) return;
                newPhoto = result.getSavedUri();
                stopPreview();
                Toast.makeText(RetakeActivity.this, "新照已保存", Toast.LENGTH_SHORT).show();
                loadComparison(newPhoto, 50);
            }
            @Override public void onError(ImageCaptureException error) {
                if (isFinishing() || isDestroyed()) return;
                busy = false;
                change.setEnabled(true);
                updateShutter();
                Toast.makeText(RetakeActivity.this, "拍摄失败，请重试", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void loadComparison(Uri saved, int position) {
        Uri manual = oldPhoto;
        boolean automatic = manual == null && canMatch();
        long time = shutterTime;
        showMessage(automatic ? "正在找相似旧照…" : "正在打开照片…", "", null);
        decoder.execute(() -> {
            Bitmap current;
            try {
                current = RetouchImages.preview(this, saved, 2048);
            } catch (Exception failure) {
                runOnUiThread(() -> showMessage("无法打开新照进行对比", "重新取景", this::requestCamera));
                return;
            }
            try {
                Uri choice = automatic ? new RetakeMatcher(getContentResolver(), cancel).find(saved, time) : manual;
                if (choice == null) {
                    showSingle(current, automatic ? "未找到相似旧照" : "");
                    return;
                }
                Bitmap old = RetouchImages.preview(this, choice, 2048);
                String date = RetakeTime.read(getContentResolver(), choice);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    oldPhoto = choice;
                    suggested |= automatic;
                    frame.setOriginal(old);
                    showFrame("前后对比");
                    oldTime.setText(getString(suggested ? R.string.suggested_photo_time : R.string.old_photo_time, date));
                    newTime.setText(getString(R.string.new_photo_time, RetakeTime.format(time)));
                    matchStatus.setVisibility(View.GONE);
                    chooseOld.setVisibility(View.GONE);
                    frame.compare(current, position);
                });
            } catch (OperationCanceledException ignored) {
                if (!cancel.isCanceled()) showSingle(current, "暂时无法读取相册");
            } catch (Exception failure) {
                showSingle(current, "暂时无法读取旧照");
            }
        });
    }

    private void showSingle(Bitmap current, String reason) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            suggested = false;
            oldPhoto = null;
            frame.setOriginal(null);
            showFrame("新照");
            frame.showNew(current);
            chooseOld.setVisibility(View.VISIBLE);
            matchStatus.setVisibility(reason.isEmpty() ? View.GONE : View.VISIBLE);
            matchStatus.setText(reason);
        });
    }

    private void stopPreview() {
        if (camera != null) {
            camera.getCameraInfo().getCameraState().removeObservers(this);
            provider.unbind(preview, capture);
            camera = null;
        }
        preview = null;
        capture = null;
    }

    @Override protected void onDestroy() {
        stopPreview();
        cancel.cancel();
        decoder.shutdownNow();
        super.onDestroy();
    }
}
