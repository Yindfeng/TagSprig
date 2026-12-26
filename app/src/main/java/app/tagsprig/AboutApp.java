package app.tagsprig;

import app.tagsprig.ui.AlbumDialog;
import app.tagsprig.ui.Motion;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.widget.*;
import app.tagsprig.ui.AlbumSheet;
import app.tagsprig.ui.AlbumUi;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class AboutApp {
    static final String EMAIL = "yf0204ind@gmail.com";
    private final Activity host;
    private final AlbumUi ui;
    private final String version;

    AboutApp(Activity host) {
        this.host = host;
        ui = new AlbumUi(host);
        try {
            PackageInfo info = host.getPackageManager().getPackageInfo(host.getPackageName(), 0);
            version = info.versionName + "（" + info.getLongVersionCode() + "）";
        } catch (PackageManager.NameNotFoundException ex) {
            throw new IllegalStateException(ex);
        }
    }

    void show() {
        AlbumSheet page = new AlbumSheet(host, "关于应用");
        LinearLayout brand = ui.column();
        brand.setGravity(Gravity.CENTER);
        brand.setPadding(0, ui.dp(24), 0, ui.dp(22));
        app.tagsprig.ui.Robin bird = new app.tagsprig.ui.Robin(host);
        bird.setContentDescription("知更鸟，点按重播");
        Motion.feedback(bird);
        bird.setOnClickListener(v -> bird.replay());
        brand.addView(bird, ui.dp(84), ui.dp(84));
        ui.gap(brand, 12);
        TextView name = ui.heading("tagsprig", 23);
        name.setGravity(Gravity.CENTER);
        brand.addView(name);
        TextView build = ui.text("版本 " + version, 14, false);
        build.setGravity(Gravity.CENTER);
        build.setTextColor(ui.muted);
        ui.gap(brand, 5);
        brand.addView(build);
        page.add(brand);
        page.group();
        page.action("意见反馈", 0, this::feedback);
        TextView email = ui.text(EMAIL, 15, false);
        email.setTextColor(ui.accent);
        email.setGravity(Gravity.CENTER_VERTICAL);
        email.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        email.setMinHeight(ui.dp(48));
        email.setContentDescription("复制邮箱 " + EMAIL);
        Motion.feedback(email);
        email.setOnClickListener(v -> copy());
        page.add(email);
        page.group();
        page.action("GitHub 项目主页", 0, () -> {
            try {
                host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Yindfeng/TagSprig")));
            } catch (RuntimeException error) { toast("未找到浏览器"); }
        });
        page.action("开源许可与第三方声明", 0, this::notices);
        page.show("关闭", null);
    }

    static Uri mail(String version) {
        String subject = "[tagsprig 反馈] Android - " + version;
        String body = "问题描述：\n\n复现步骤：\n\n期望效果：\n\n其他建议：\n\n────────────────\n应用版本："
                + version + "\n操作系统：Android\n系统版本：" + Build.VERSION.RELEASE;
        return Uri.parse("mailto:" + EMAIL + "?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body));
    }

    private void feedback() {
        try { host.startActivity(new Intent(Intent.ACTION_SENDTO, mail(version))); }
        catch (RuntimeException unavailable) {
            new AlbumDialog.Builder(host).setTitle("无法打开邮件应用").setMessage(EMAIL)
                    .setNegativeButton("取消", null).setPositiveButton("复制邮箱", (d, i) -> copy()).show();
        }
    }

    private void copy() {
        try {
            host.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("邮箱", EMAIL));
            if (Build.VERSION.SDK_INT < 33) toast("邮箱已复制");
        } catch (RuntimeException error) { toast("暂时无法复制"); }
    }

    private void notices() {
        try {
            String[] names = host.getAssets().list("notices");
            if (names == null || names.length == 0) throw new IOException();
            AlbumSheet list = new AlbumSheet(host, "开源许可与第三方声明");
            for (String file : names) list.action(file, 0, () -> read(file));
            list.show("返回", this::show);
        } catch (IOException ex) { toast("无法读取声明"); }
    }

    private void read(String file) {
        new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    host.getAssets().open("notices/" + file), StandardCharsets.UTF_8))) {
                StringBuilder text = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) text.append(line).append('\n');
                host.runOnUiThread(() -> {
                    if (host.isDestroyed() || host.isFinishing()) return;
                    new AlbumDialog.Builder(host).setTitle(file).setMessage(text)
                            .setPositiveButton("返回", (d,i) -> notices()).show();
                });
            } catch (IOException ex) { host.runOnUiThread(() -> toast("无法读取声明")); }
        }).start();
    }

    private void toast(String text) { Toast.makeText(host, text, Toast.LENGTH_SHORT).show(); }
}
