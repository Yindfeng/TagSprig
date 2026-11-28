package app.tagsprig;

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

public class RetouchActivity extends Activity {
    private static final int REF = 21, BATCH = 22;
    private RetouchUi ui;
    private LinearLayout body;
    private Uri reference;
    private ArrayList<Uri> batch = new ArrayList<>();
    private String trial = "";
    private int trialStep;
    private final Map<Uri,Bitmap> thumbnails = new HashMap<>();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { render(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new RetouchUi(this);
        if (state != null) {
            reference = state.getParcelable("reference");
            batch = state.getParcelableArrayList("batch");
            trial = state.getString("trial", "");
            trialStep = state.getInt("step");
        }
        ContextCompat.registerReceiver(this, changes, new IntentFilter(RetouchService.CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override protected void onResume() { super.onResume(); render(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelable("reference", reference);
        out.putParcelableArrayList("batch", batch);
        out.putString("trial", trial);
        out.putInt("step", trialStep);
    }
    @Override protected void onDestroy() { unregisterReceiver(changes); loader.shutdownNow(); super.onDestroy(); }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(RetouchUi.PAPER);
        scroll.setOnApplyWindowInsetsListener((v,i) -> {
            android.graphics.Insets bars = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return i;
        });
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        body = ui.column();
        int pad = ui.dp(22);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        setContentView(scroll);
        body.addView(ui.text("修图助手", 28, true));
        ui.gap(body, 6);
        if (RetouchService.active) {
            body.addView(ui.text("会话进行中 · 点屏幕边缘的把手选图", 15, false));
            ui.gap(body, 24);
            Intent launcher = getPackageManager().getLaunchIntentForPackage(Xingtu.PACKAGE);
            if (launcher != null) {
                addButton("打开醒图", false, () -> {
                    try { startActivity(launcher); }
                    catch (ActivityNotFoundException e) { toast("请从桌面打开醒图"); }
                });
                ui.gap(body, 8);
            }
            addButton("结束会话", true, () -> stopService(new Intent(this, RetouchService.class)));
            return;
        }
        body.addView(ui.text("一张固定参考图，配一组在醒图里手动切换的照片。", 15, false));
        ui.gap(body, 20);
        body.addView(ui.text("固定参考图", 18, true));
        ui.gap(body, 6);
        if (reference != null) {
            ImageView cover = thumb(reference, "固定参考图");
            body.addView(cover, -1, ui.dp(102));
            ui.gap(body, 6);
        }
        addButton(reference == null ? "选择参考图" : "更换参考图", false, () -> pick(REF));
        ui.gap(body, 18);
        body.addView(ui.text("待修队列" + (batch.isEmpty() ? "" : " · " + batch.size() + " 张"), 18, true));
        ui.gap(body, 6);
        if (!batch.isEmpty()) {
            LinearLayout row = new LinearLayout(this);
            for (int n = 0; n < batch.size(); n++) {
                ImageView item = thumb(batch.get(n), "待修图 " + (n + 1));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(64), 1);
                lp.setMarginEnd(ui.dp(3));
                row.addView(item, lp);
            }
            body.addView(row);
            ui.gap(body, 6);
        }
        Button choose = addButton(batch.isEmpty() ? "选择 3～5 张待修图" : "重选待修图", false, () -> pick(BATCH));
        choose.setEnabled(reference != null);
        ui.gap(body, 18);
        String status = !Xingtu.installed(this) ? "本机未安装醒图 · 可体验悬浮队列"
                : Xingtu.verified(this).isEmpty() ? "直达编辑页待验证 · 当前使用手动导入" : "此版本已人工确认 JPG 可直达编辑页";
        body.addView(ui.text(status, 14, false));
        ui.gap(body, 8);
        if (trialStep != 0) {
            addButton("记录第 " + trialStep + " 张的验证结果", false, this::trialResult);
        } else {
            addButton("验证醒图入口", false, this::compatibility);
        }
        ui.gap(body, 8);
        Button start = addButton("开始会话", true, this::begin);
        start.setEnabled(RetouchImages.validBatch(batch, reference) && trialStep == 0);
        start.setAlpha(start.isEnabled() ? 1 : .5f);
    }

    private ImageView thumb(Uri uri, String desc) {
        ImageView view = new ImageView(this);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setContentDescription(desc);
        view.setBackground(ui.bg(RetouchUi.PALE, 10));
        view.setClipToOutline(true);
        if (thumbnails.containsKey(uri)) view.setImageBitmap(thumbnails.get(uri));
        else loader.execute(() -> {
            try {
                Bitmap image = RetouchImages.preview(this, uri, 300);
                runOnUiThread(() -> {
                    if (isDestroyed() || (!uri.equals(reference) && !batch.contains(uri))) return;
                    thumbnails.put(uri, image);
                    view.setImageBitmap(image);
                });
            } catch (Exception ignored) { }
        });
        return view;
    }

    private Button addButton(String text, boolean primary, Runnable onClick) {
        Button b = ui.button(text, primary, onClick);
        body.addView(b, -1, ui.dp(48));
        return b;
    }
    private void pick(int request) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        i.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request == BATCH);
        try { startActivityForResult(i, request); }
        catch (ActivityNotFoundException e) { toast("设备上没有图片选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || (request != REF && request != BATCH)) return;
        ArrayList<Uri> chosen = RetouchImages.selection(data);
        if (chosen.isEmpty()) return;
        if (request == REF && !batch.contains(chosen.get(0))) reference = chosen.get(0);
        else if (request == BATCH && RetouchImages.validBatch(chosen, reference)) batch = chosen;
        else { toast("请将参考图与 3～5 张不同的待修图分开选择"); return; }
        trialStep = 0;
        thumbnails.keySet().removeIf(uri -> !uri.equals(reference) && !batch.contains(uri));
        render();
    }

    private void begin() {
        if (!RetouchImages.validBatch(batch, reference)) return;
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

    private void compatibility() {
        String help = "先在系统相册分享一张 JPG，或在文件管理器用「打开方式」。观察醒图是否出现，以及打开后是否直接显示这张图的编辑画布。";
        if (!Xingtu.installed(this) || batch.size() < 3) {
            new AlertDialog.Builder(this).setTitle("待真机验证").setMessage(help + "\n\n在装有醒图的手机选好两张不同的 JPG 作为队列前两张，再在这里验证冷启动和再次交图。")
                    .setPositiveButton("知道了", null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("选择要验证的标准入口").setItems(Xingtu.LABELS, (d,n) -> {
            trial = Xingtu.ACTIONS[n];
            Xingtu.record(this, "");
            testPhoto(1);
        }).setNegativeButton("使用手动导入", (d,w) -> { Xingtu.record(this, ""); render(); }).show();
    }

    private void testPhoto(int step) {
        try {
            Intent i = Xingtu.candidate(this, trial, batch.get(step - 1));
            if (i == null) { toast("无匹配的 JPG 入口，使用手动导入"); trialStep = 0; render(); return; }
            trialStep = step;
            startActivity(i);
        } catch (RuntimeException e) { trialStep = 0; toast("无法发起，使用手动导入"); render(); }
    }

    private void trialResult() {
        String name = RetouchImages.name(getContentResolver(), batch.get(trialStep - 1), "测试图片");
        new AlertDialog.Builder(this).setTitle("醒图打开了「" + name + "」吗？")
                .setItems(new String[]{"正确图片的编辑页", "只有首页／仍是上一张", "没有入口／打开失败"}, (d,n) -> {
                    if (n == 0 && trialStep == 1) { testPhoto(2); return; }
                    Xingtu.record(this, n == 0 ? trial : "");
                    trialStep = 0;
                    render();
                }).show();
    }
    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
}
