package app.tagsprig.sync;

import app.tagsprig.ui.AlbumDialog;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.method.DigitsKeyListener;
import android.view.*;
import android.widget.*;
import app.tagsprig.ui.*;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Date;

public final class SyncActivity extends Activity {
    private AlbumUi ui;
    private LinearLayout page;
    private SharedPreferences prefs;
    private volatile PhoneLink pairing;
    private long receipt;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p,k) -> {
        if ("status".equals(k) || "pending".equals(k) || "last".equals(k)) render();
    };

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(AlbumPalette.appearance(base)); }
    @Override protected void onCreate(Bundle saved) {
        setTheme(app.tagsprig.R.style.TagSprigTheme);
        super.onCreate(saved);
        prefs = ExportSync.settings(this);
        ui = new AlbumUi(this);
        ScrollView scroll = ui.scroll();
        scroll.setBackgroundResource(app.tagsprig.R.drawable.paper);
        page = ui.column();
        scroll.addView(page);
        getWindow().setDecorFitsSystemWindows(false);
        scroll.setOnApplyWindowInsetsListener((v,insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                    | WindowInsets.Type.displayCutout());
            v.setPadding(i.left+ui.dp(20),i.top+ui.dp(10),i.right+ui.dp(20),i.bottom+ui.dp(18));
            return insets;
        });
        setContentView(scroll);
        Motion.enter(page,10);
        receipt = prefs.getLong("last",0);
        render();
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    private void line(String text, boolean title) {
        TextView item = title ? ui.heading(text,20) : ui.text(text,15,false);
        item.setTextColor(title ? ui.ink : ui.muted);
        item.setLineSpacing(ui.dp(4),1);
        page.addView(item);
        if (text.contains("待传")) Motion.enter(item, 4);
        ui.gap(page,12);
    }

    private void button(String text,boolean primary,Runnable action) {
        page.addView(ui.button(text,primary,action),-1,ui.dp(48));
        ui.gap(page,12);
    }

    private void render() {
        page.removeAllViews();
        Button back = ui.button("‹  返回",false,this::finish);
        back.setBackground(null);
        back.setTextColor(ui.accent);
        page.addView(back,-2,ui.dp(48));
        page.addView(ui.heading("电脑同步",34));
        ui.gap(page,12);
        FrameLayout devices = new FrameLayout(this);
        ImageView link = new ImageView(this);
        link.setImageResource(app.tagsprig.R.drawable.calendar_link);
        boolean connected = prefs.contains("pin");
        link.setAlpha(connected ? 1f : .68f);
        devices.addView(link,new FrameLayout.LayoutParams(ui.dp(154),ui.dp(48),Gravity.CENTER));
        page.addView(devices,-1,ui.dp(62));
        long lastAck = prefs.getLong("last",0);
        if (connected && lastAck>receipt && Motion.enabled(this)) {
            ImageView card = new ImageView(this);
            card.setImageResource(app.tagsprig.R.drawable.calendar_print);
            devices.addView(card,new FrameLayout.LayoutParams(ui.dp(32),ui.dp(32),Gravity.CENTER));
            card.setTranslationX(-ui.dp(54));
            card.animate().translationX(ui.dp(44)).alpha(0).setDuration(450).start();
        }
        receipt = lastAck;
        ui.gap(page,12);
        if (!prefs.contains("pin")) {
            line("修好，存到电脑",true);
            line("在 Windows 版打开「手机同步」，选择接收位置并开始配对。两台设备请连接同一 Wi-Fi。",false);
            EditText host = new EditText(this);
            ui.styleInput(host);
            host.setBackground(ui.bg(ui.surface,14));
            host.setKeyListener(DigitsKeyListener.getInstance("0123456789.。．"));
            host.setSingleLine();
            host.setHint("电脑显示的地址，如 192.168.1.20");
            host.setTextColor(ui.ink);
            page.addView(host);
            ui.gap(page,14);
            button("连接电脑",true,() -> pair(PhoneLink.normalize(host.getText().toString())));
            line("配对不会发送照片。只在两端号码完全一致时允许连接。",false);
            return;
        }
        boolean on = prefs.getBoolean("on",false);
        Uri source = Uri.parse(prefs.getString("tree",""));
        boolean fromApp = PhotoSource.isSource(source);
        boolean configured = fromApp || "content".equals(source.getScheme());
        line("已配对   " + prefs.getString("host",""),true);
        button("更新电脑地址",false,() -> {
            EditText ip = new EditText(this);
            ui.styleInput(ip);
            ip.setText(prefs.getString("host",""));
            ip.setKeyListener(DigitsKeyListener.getInstance("0123456789.。．"));
            new AlbumDialog.Builder(this).setTitle("仅连接原配对电脑").setView(ip)
                .setPositiveButton("更新",(d,w) -> {
                    String host = PhoneLink.normalize(ip.getText().toString());
                    try { PhoneLink.address(host); }
                    catch (IOException e) { toast("请输入局域网地址"); return; }
                    prefs.edit().putString("host",host).apply();
                    render(); SyncJob.refresh(this);
                }).setNegativeButton("取消",null).show();
        });
        ui.gap(page,12);
        line(configured ? (on ? "自动同步已开启" : "已暂停") : "选择同步范围",true);
        if (configured) {
            line(fromApp ? PhotoSource.from(source).label(this) : ExportSync.folder(source),false);
            if (on) {
                line(prefs.getString("status","等待新成片") + "  ·  待传 " + prefs.getInt("pending",0),false);
                long last = prefs.getLong("last",0);
                if (last > 0) line("上次成功  " + java.text.DateFormat.getDateTimeInstance().format(new Date(last)),false);
                button("立即检查",true,() -> { toast("正在检查新成片"); SyncJob.refresh(this); });
            }
            button(on ? "暂停同步" : "继续同步",!on,() -> {
                if (on) ExportSync.pause(this);
                else { prefs.edit().putBoolean("on",true).apply(); SyncJob.refresh(this); }
                render();
            });
        }
        button(configured ? "更换同步范围" : "选一张成片识别来源",!configured,
                configured ? this::chooseMode : this::chooseSource);
        if (!configured) button("直接选择文件夹",false,this::chooseFolder);
        if (!configured) line("按样片识别保存它的应用和目录，只传同一来源的新图。也可以选择专用文件夹，接收各个应用存入的照片。",false);
        else line(fromApp ? "只传所选应用新存入该目录的照片，跳过来源不明的图片。"
                : "同步该目录直接新增或修改的照片，不区分应用，不含子目录。",false);
        line("支持 JPG、PNG、WebP、HEIC、AVIF，单张最多 128 MB。离线时请保留文件，恢复后会补传。",false);
        button("解除配对",false,() -> new AlbumDialog.Builder(this).setTitle("解除配对？")
            .setMessage("停止传输并清除待传记录。已收文件保留。重新连接时，也需在电脑上解除配对。")
            .setPositiveButton("解除",(d,w) -> {
                ExportSync.pause(this);
                String old = prefs.getString("tree",null);
                prefs.edit().clear().apply();
                getSharedPreferences("export-ledger",0).edit().clear().apply();
                release(old); render();
            }).setNegativeButton("取消",null).show());
    }

    private void chooseMode() {
        AlbumSheet sheet = new AlbumSheet(this,"同步范围");
        sheet.action("选一张成片识别来源",0,this::chooseSource);
        sheet.action("直接选择文件夹",0,this::chooseFolder);
        sheet.show("取消",null);
    }

    private void chooseFolder() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),1);
    }

    private void chooseSource() {
        if (!PhotoSource.canRead(this)) {
            new AlbumDialog.Builder(this).setTitle("按来源识别需要相册权限")
                    .setMessage("可直接选择专用文件夹，无需开放整个相册。也可以在系统设置中允许 tagsprig 读取所有照片，再按来源选择。")
                    .setNegativeButton("设置",(d,w) -> startActivity(new Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()))))
                    .setPositiveButton("选择文件夹",(d,w) -> chooseFolder()).show();
            return;
        }
        ExportSync.work.execute(() -> {
            try {
                java.util.Map<Uri,PhotoSource> samples = PhotoSource.recent(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    AlbumSheet sheet = new AlbumSheet(this,"按来源选择 · 每个来源显示最近一张");
                    for (java.util.Map.Entry<Uri,PhotoSource> entry : samples.entrySet()) {
                        PhotoSource item = entry.getValue();
                        LinearLayout row = new LinearLayout(this);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(ui.dp(12),ui.dp(10),ui.dp(12),ui.dp(10));
                        ImageView image = new ImageView(this);
                        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        image.setBackground(ui.bg(ui.pale,10));
                        image.setClipToOutline(true);
                        row.addView(image,ui.dp(64),ui.dp(64));
                        ui.gap(row,12);
                        row.addView(ui.text(item.label(this),15,false),new LinearLayout.LayoutParams(0,-2,1));
                        sheet.actionView(row,() -> confirmSource(item));
                        ExportSync.work.execute(() -> {
                            try {
                                android.graphics.Bitmap thumb = getContentResolver().loadThumbnail(
                                        entry.getKey(),new android.util.Size(192,192),null);
                                image.post(() -> image.setImageBitmap(thumb));
                            } catch (IOException | RuntimeException ignored) { }
                        });
                    }
                    if (samples.isEmpty()) sheet.add(ui.text("没有可识别来源的近期照片",15,false));
                    sheet.group();
                    sheet.action("找不到来源？直接选择文件夹",0,this::chooseFolder);
                    sheet.show("取消",null);
                });
            } catch (RuntimeException error) {
                runOnUiThread(() -> toast("未能识别来源，可改选专用文件夹"));
            }
        });
    }

    private void confirmSource(PhotoSource source) {
        new AlbumDialog.Builder(this).setTitle("同步这个来源的新照片？")
                .setMessage(source.label(this) + "\n\n只传这个应用今后存入该目录的图片，包含它保存的所有新图。"
                        + "样片和旧图不传。接收电脑 " + prefs.getString("host","")
                        + (prefs.getInt("pending",0) > 0 ? "\n更换来源将清空待传记录。" : ""))
                .setNegativeButton("取消",null).setPositiveButton("开启",(d,w) -> enable(source.key)).show();
    }

    private void pair(String host) {
        if (pairing != null) return;
        try { PhoneLink.address(host); } catch (IOException e) { toast("请输入电脑显示的局域网地址"); return; }
        page.removeAllViews();
        line("正在连接 " + host,true);
        PhoneLink link = new PhoneLink();
        pairing = link;
        button("取消",false,() -> { pairing = null; link.close(); render(); });
        ExportSync.work.execute(() -> {
            try (PhoneLink channel = link) {
                channel.open(this,host,null);
                String[] number = new String[1];
                String[] keys = channel.pair(code -> {
                    number[0] = code;
                    runOnUiThread(() -> {
                        if (pairing != link) return;
                        page.addView(ui.text(code,32,true));
                        line("请确认电脑上显示相同号码，并在电脑上点「是」。",false);
                    });
                });
                runOnUiThread(() -> {
                    if (pairing != link || isFinishing() || isDestroyed()) return;
                    pairing = null;
                    new AlbumDialog.Builder(this).setTitle("确认电脑上的号码")
                            .setMessage(number[0] + "\n请确认你刚才在自己的电脑上看到了相同号码，并已允许配对。")
                            .setNegativeButton("不匹配", (d,i) -> render())
                            .setPositiveButton("号码一致", (d,i) -> {
                                prefs.edit().putString("pin",keys[0]).putString("key",keys[1]).putString("host",host).apply();
                                render();
                            }).setOnCancelListener(d -> render()).show();
                });
            } catch (GeneralSecurityException | IOException | RuntimeException ex) {
                runOnUiThread(() -> {
                    if (pairing != link) return;
                    pairing = null; render();
                    line("配对未完成。请检查同一 Wi-Fi、电脑地址和防火墙，并在电脑重新开始配对。",false);
                });
            }
        });
    }

    private void toast(String message) { Toast.makeText(this,message,Toast.LENGTH_LONG).show(); }

    private void release(String old) {
        if (old == null || !"content".equals(Uri.parse(old).getScheme()) || old.equals(getSharedPreferences("folders",0).getString("tree",null))) return;
        try { getContentResolver().releasePersistableUriPermission(Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) { }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != 1 || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        String name;
        try { name = ExportSync.folder(tree); }
        catch (IllegalArgumentException ex) { toast("请选择手机本地的导出子目录"); return; }
        if (tree.toString().equals(prefs.getString("tree",null))) {
            try { getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException denied) { toast("未取得读取授权"); return; }
            SyncJob.refresh(this); return;
        }
        new AlbumDialog.Builder(this).setTitle("开启自动同步？").setMessage("文件夹 /" + name +
                "\n全部新增或修改的照片都将发送到 " + prefs.getString("host","") +
                "，包括其他应用存到这里的照片。建议选择专用成片目录。已有照片不传，更换目录将清空原待传记录。")
            .setNegativeButton("取消",null).setPositiveButton("开启",(d,w) -> enable(tree)).show();
    }

    private void enable(Uri tree) {
        String old = prefs.getString("tree",null);
        if (!PhotoSource.isSource(tree)) try {
            getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ex) { toast("请允许持续读取这个文件夹"); return; }
        ExportSync.pause(this);
        page.removeAllViews();
        line("正在跳过已有照片…",true);
        ExportSync.work.execute(() -> {
            try {
                ExportSync.baseline(this,tree);
                prefs.edit().putString("tree",tree.toString()).putBoolean("on",true)
                    .remove("status").remove("pending").remove("last").apply();
                release(old);
                SyncJob.refresh(this);
            } catch (IOException | RuntimeException e) {
                release(tree.toString());
                runOnUiThread(() -> toast("无法读取成片来源，请检查授权并重新选择"));
            }
            runOnUiThread(() -> { if (!isDestroyed()) render(); });
        });
    }

    @Override protected void onResume() {
        super.onResume();
        SyncJob.refresh(this);
    }

    @Override protected void onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        PhoneLink link = pairing;
        pairing = null;
        if (link != null) link.close();
        super.onDestroy();
    }
}
