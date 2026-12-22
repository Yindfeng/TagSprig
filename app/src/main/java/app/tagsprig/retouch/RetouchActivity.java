package app.tagsprig.retouch;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.core.content.ContextCompat;
import java.util.*;
import java.util.concurrent.*;
import app.tagsprig.R;
import app.tagsprig.media.PhotoUris;
import app.tagsprig.ui.AlbumPalette;
import app.tagsprig.ui.AlbumUi;

public class RetouchActivity extends Activity {
    private static final int REF = 21, BATCH = 22;
    private AlbumUi ui;
    private LinearLayout body;
    private Uri reference;
    private ArrayList<Uri> batch = new ArrayList<>();
    private final Map<Uri,Bitmap> thumbnails = new HashMap<>();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { render(); }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AlbumPalette.appearance(base));
    }

    public static void fromPicks(Activity host, ArrayList<Uri> photos) {
        if (RetouchService.active) {
            Toast.makeText(host, "请先结束正在进行的修图会话", Toast.LENGTH_SHORT).show();
            return;
        }
        host.startActivity(new Intent(host, RetouchActivity.class).putParcelableArrayListExtra("picks", photos));
    }

    @Override public void onCreate(Bundle state) {
        setTheme(AlbumPalette.current(this).theme);
        super.onCreate(state);
        ui = new AlbumUi(this);
        if (state != null) {
            reference = state.getParcelable("reference");
            batch = state.getParcelableArrayList("batch");
        } else if (getIntent().hasExtra("picks")) {
            batch = getIntent().getParcelableArrayListExtra("picks");
        } else {
            ArrayList<Uri> saved = RetouchSelection.lastSelection(this);
            if (!saved.isEmpty()) { reference = saved.remove(0); batch = saved; }
        }
        ContextCompat.registerReceiver(this, changes, new IntentFilter(RetouchService.CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override protected void onResume() {
        super.onResume();
        setTheme(AlbumPalette.current(this).theme);
        ui = new AlbumUi(this);
        render();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelable("reference", reference);
        out.putParcelableArrayList("batch", batch);
    }
    @Override protected void onDestroy() { unregisterReceiver(changes); loader.shutdownNow(); super.onDestroy(); }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.paper);
        scroll.setOnApplyWindowInsetsListener((v,i) -> {
            android.graphics.Insets bars = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return i;
        });
        getWindow().setDecorFitsSystemWindows(false);
        body = ui.column();
        int pad = ui.dp(22);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        setContentView(scroll);
        boolean active = RetouchService.active;
        if (active) {
            reference = RetouchService.currentReference;
            batch = RetouchService.currentBatch();
        }
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setContentDescription("返回");
        back.setBackground(ui.bg(ui.surface, 24));
        back.setOnClickListener(v -> finish());
        header.addView(back, ui.dp(48), ui.dp(48));
        ui.gap(header, 12);
        TextView heading = ui.text("修图助手", 29, true);
        heading.setSingleLine();
        heading.setAutoSizeTextTypeUniformWithConfiguration(17, 29, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        header.addView(heading, new LinearLayout.LayoutParams(0, ui.dp(50), 1));
        if (reference != null && !active) {
            Button clear = link("清空", () -> {
                reference = null;
                batch.clear();
                thumbnails.clear();
                RetouchSelection.remember(this, null, batch);
                render();
            });
            clear.setContentDescription("清空这组选图");
            header.addView(clear, -2, ui.dp(48));
        }
        body.addView(header);
        ui.gap(body, 22);
        Runnable change = active ? () -> ReferencePickerActivity.open(this) : () -> pick(REF);
        if (active) {
            // Leave the left of the row free for the floating reference at its initial position.
            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END);
            actions.addView(link("更换参考图", change), -2, ui.dp(48));
            body.addView(actions);
            ui.gap(body, 3);
        } else {
            section("参考图", reference == null ? null : change);
        }
        int coverHeight = Math.min(270, Math.round(getResources().getConfiguration().screenWidthDp * .56f));
        if (reference == null) {
            placeholder("选择参考图", R.drawable.tab_photos, coverHeight, change);
        } else {
            ImageView cover = thumb(reference, "更换参考图");
            cover.setOnClickListener(v -> change.run());
            cover.setBackground(ui.bg(ui.pale, 24));
            body.addView(cover, -1, ui.dp(coverHeight));
        }
        ui.gap(body, 22);
        if (reference != null || !batch.isEmpty()) {
            section(batch.isEmpty() ? "待修照片" : "待修照片  ·  " + batch.size(),
                    active || reference == null || batch.isEmpty() ? null : () -> pick(BATCH));
            if (batch.isEmpty()) {
                placeholder("选择 1～10 张照片", R.drawable.tab_retouch, 116, () -> pick(BATCH));
            } else {
                LinearLayout row = new LinearLayout(this);
                int edge = Math.max(80, Math.min(128, (getResources().getConfiguration().screenWidthDp - 64) / 3));
                for (int n = 0; n < batch.size(); n++) {
                    ImageView item = thumb(batch.get(n), "待修图 " + (n + 1));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(edge), ui.dp(edge));
                    if (n > 0) lp.setMarginStart(ui.dp(10));
                    row.addView(item, lp);
                }
                HorizontalScrollView strip = new HorizontalScrollView(this);
                strip.setHorizontalScrollBarEnabled(false);
                strip.addView(row);
                body.addView(strip);
            }
        }
        if (active || RetouchSelection.validBatch(batch, reference)) {
            ui.gap(body, 34);
            Button action = active ? ui.button("结束会话", true, () -> stopService(new Intent(this, RetouchService.class)))
                    : ui.button("开始会话", true, this::begin);
            action.setTextSize(17);
            action.setBackground(ui.bg(ui.accent, 28));
            body.addView(action, -1, ui.dp(56));
        }
        ui.gap(body, 15);
        TextView hint = ui.text(active ? "轻点屏幕边缘的把手切换照片" :
                reference == null ? "修图时，参考图会悬浮在画布旁" :
                batch.isEmpty() ? "选好一组，修图时逐张切换" : "从屏幕边缘展开待修队列", 14, false);
        hint.setTextColor(getColor(R.color.muted));
        hint.setGravity(Gravity.CENTER);
        body.addView(hint);
    }

    private Button link(String title, Runnable action) {
        Button button = ui.button(title, false, action);
        button.setBackground(null);
        button.setTextColor(ui.accent);
        button.setTextSize(15);
        button.setMinWidth(ui.dp(48));
        button.setMinimumWidth(ui.dp(48));
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private void section(String title, Runnable replace) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(ui.text(title, 19, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (replace != null) {
            Button button = link("更换", replace);
            button.setContentDescription("更换" + title);
            line.addView(button, -2, ui.dp(48));
        }
        body.addView(line, -1, ui.dp(48));
        ui.gap(body, 3);
    }

    private void placeholder(String title, int icon, int height, Runnable click) {
        LinearLayout well = ui.column();
        well.setGravity(Gravity.CENTER);
        well.setBackground(ui.bg(ui.surface, 24));
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        glyph.setColorFilter(ui.accent);
        glyph.setBackground(ui.bg(ui.pale, 30));
        int pad = ui.dp(13);
        glyph.setPadding(pad, pad, pad, pad);
        well.addView(glyph, ui.dp(54), ui.dp(54));
        ui.gap(well, 10);
        TextView label = ui.text(title, 16, true);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(ui.accent);
        well.addView(label);
        well.setOnClickListener(v -> click.run());
        body.addView(well, -1, ui.dp(height));
    }

    private ImageView thumb(Uri uri, String desc) {
        ImageView view = new ImageView(this);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setContentDescription(desc);
        view.setBackground(ui.bg(ui.pale, 17));
        view.setClipToOutline(true);
        if (thumbnails.containsKey(uri)) view.setImageBitmap(thumbnails.get(uri));
        else {
            int size = uri.equals(reference) ? 1200 : 400;
            loader.execute(() -> {
                try {
                    Bitmap image = PhotoUris.preview(this, uri, size);
                    runOnUiThread(() -> {
                        if (isDestroyed() || (!uri.equals(reference) && !batch.contains(uri))) return;
                        thumbnails.put(uri, image);
                        view.setImageBitmap(image);
                    });
                } catch (Exception ignored) { }
            });
        }
        return view;
    }

    private void pick(int request) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request == BATCH);
        try { startActivityForResult(i, request); }
        catch (ActivityNotFoundException e) { toast("设备上没有图片选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || (request != REF && request != BATCH)) return;
        ArrayList<Uri> chosen = PhotoUris.selection(data);
        if (chosen.isEmpty()) return;
        if (request == REF && !batch.contains(chosen.get(0))) reference = chosen.get(0);
        else if (request == BATCH && RetouchSelection.validBatch(chosen, reference)) batch = chosen;
        else { toast("请将参考图与 1～10 张不同的待修图分开选择"); return; }
        RetouchSelection.remember(this, reference, batch);
        thumbnails.keySet().removeIf(uri -> !uri.equals(reference) && !batch.contains(uri));
        render();
    }

    private void begin() {
        if (!RetouchSelection.validBatch(batch, reference)) return;
        if (!Settings.canDrawOverlays(this)) {
            new AlertDialog.Builder(this).setTitle("允许显示参考图和边缘把手")
                    .setMessage("在系统设置中为 TagSprig 开启「显示在其他应用上层」，返回后点「开始会话」。")
                    .setPositiveButton("去设置", (d,w) -> {
                        try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
                        catch (ActivityNotFoundException e) { toast("请在系统设置中授权"); }
                    }).setNegativeButton("取消", null).show();
            return;
        }
        Intent service = new Intent(this, RetouchService.class).setData(reference).putParcelableArrayListExtra("batch", batch);
        ClipData grants = ClipData.newRawUri("reference", reference);
        for (Uri uri : batch) grants.addItem(new ClipData.Item(uri));
        service.setClipData(grants);
        service.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startForegroundService(service);
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
}
