package app.tagsprig.sync;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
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
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p,k) -> {
        if ("status".equals(k) || "pending".equals(k) || "last".equals(k)) render();
    };

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(AlbumPalette.appearance(base)); }
    @Override protected void onCreate(Bundle saved) {
        setTheme(AlbumPalette.current(this).theme);
        super.onCreate(saved);
        prefs = ExportSync.settings(this);
        ui = new AlbumUi(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.paper);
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
        render();
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    private void line(String text, boolean title) {
        TextView item = ui.text(text,title ? 19 : 15,title);
        item.setTextColor(title ? ui.ink : ui.muted);
        item.setLineSpacing(ui.dp(4),1);
        page.addView(item);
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
        page.addView(back,-2,ui.dp(46));
        page.addView(ui.text("电脑同步",32,true));
        ui.gap(page,16);
        if (!prefs.contains("pin")) {
            line("修好，存到电脑",true);
            line("在 Windows 版打开「手机同步」，选择接收位置并开始配对。两台设备请连接同一 Wi-Fi。",false);
            EditText host = new EditText(this);
            ui.styleInput(host);
            host.setBackground(ui.bg(ui.surface,14));
            host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            host.setSingleLine();
            host.setHint("电脑显示的地址，如 192.168.1.20");
            host.setTextColor(ui.ink);
            page.addView(host);
            ui.gap(page,14);
            button("连接电脑",true,() -> pair(host.getText().toString().trim()));
            line("配对不会发送照片。只在两端号码完全一致时允许连接。",false);
            return;
        }
        boolean on = prefs.getBoolean("on",false);
        line("已配对   " + prefs.getString("host",""),true);
        button("更新电脑地址",false,() -> {
            EditText ip = new EditText(this);
            ip.setText(prefs.getString("host",""));
            ip.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            new AlertDialog.Builder(this).setTitle("仅连接原配对电脑").setView(ip)
                .setPositiveButton("更新",(d,w) -> {
                    String host = ip.getText().toString().trim();
                    try { PhoneLink.address(host); }
                    catch (IOException e) { toast("请输入局域网地址"); return; }
                    prefs.edit().putString("host",host).apply();
                    render(); SyncJob.refresh(this);
                }).setNegativeButton("取消",null).show();
        });
        ui.gap(page,12);
        line(on ? "自动同步已开启" : prefs.contains("tree") ? "已暂停" : "选择修图软件的导出位置",true);
        if (prefs.contains("tree")) {
            line(ExportSync.folder(Uri.parse(prefs.getString("tree",""))),false);
            if (on) {
                line(prefs.getString("status","等待新成片") + "  ·  待传 " + prefs.getInt("pending",0),false);
                long last = prefs.getLong("last",0);
                if (last > 0) line("上次成功  " + java.text.DateFormat.getDateTimeInstance().format(new Date(last)),false);
                button("立即检查",true,() -> { toast("正在检查导出文件夹"); SyncJob.refresh(this); });
            }
            button(on ? "暂停同步" : "继续同步",!on,() -> {
                if (on) ExportSync.pause(this);
                else { prefs.edit().putBoolean("on",true).apply(); SyncJob.refresh(this); }
                render();
            });
        }
        button(prefs.contains("tree") ? "更换导出文件夹" : "选择文件夹", !prefs.contains("tree"),
            () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),1));
        line("仅同步开启后该目录直接新增或更新的照片，不含子文件夹。暂停或电脑离线期间请保留文件，恢复后会补传。",false);
        line("支持 JPG、PNG、WebP、HEIC、AVIF，单张最多 128 MB。后台检查可能延迟。电脑上的副本不会随手机删除。",false);
        button("解除配对",false,() -> new AlertDialog.Builder(this).setTitle("解除配对？")
            .setMessage("停止传输并清除待传记录。已收文件保留。重新连接时，也需在电脑上解除配对。")
            .setPositiveButton("解除",(d,w) -> {
                ExportSync.pause(this);
                String old = prefs.getString("tree",null);
                prefs.edit().clear().apply();
                getSharedPreferences("export-ledger",0).edit().clear().apply();
                release(old); render();
            }).setNegativeButton("取消",null).show());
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
                    new AlertDialog.Builder(this).setTitle("确认电脑上的号码")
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
        if (old == null || old.equals(getSharedPreferences("folders",0).getString("tree",null))) return;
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
        new AlertDialog.Builder(this).setTitle("开启自动同步？").setMessage("文件夹 /" + name +
                "\n全部新增或修改的照片都将发送到 " + prefs.getString("host","") +
                "，包括其他应用存到这里的照片。建议选择专用成片目录。已有照片不传，更换目录将清空原待传记录。")
            .setNegativeButton("取消",null).setPositiveButton("开启",(d,w) -> enable(tree)).show();
    }

    private void enable(Uri tree) {
        String old = prefs.getString("tree",null);
        try { getContentResolver().takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ex) { toast("请允许持续读取这个文件夹"); return; }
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
                runOnUiThread(() -> toast("无法读取文件夹，请重新选择"));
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
