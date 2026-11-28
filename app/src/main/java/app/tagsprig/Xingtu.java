package app.tagsprig;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import java.util.Objects;

final class Xingtu {
    static final String PACKAGE = "com.xt.retouch";
    static final String[] ACTIONS = {Intent.ACTION_SEND, Intent.ACTION_VIEW};
    static final String[] LABELS = {"系统分享", "打开方式"};

    static Intent handoff(String action, Uri uri, String mime) {
        Intent intent = new Intent(action).setPackage(PACKAGE);
        if (Intent.ACTION_SEND.equals(action)) intent.setType(mime).putExtra(Intent.EXTRA_STREAM, uri);
        else intent.setDataAndType(uri, mime);
        intent.setClipData(ClipData.newRawUri("photo", uri));
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static String key(Context c) {
        try {
            return Build.FINGERPRINT + "/" + c.getPackageManager().getPackageInfo(PACKAGE, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) { return ""; }
    }

    static boolean installed(Context c) { return !key(c).isEmpty(); }
    static SharedPreferences preferences(Context c) { return c.getSharedPreferences("xingtu-route", Context.MODE_PRIVATE); }
    static void record(Context c, String action) {
        preferences(c).edit().putString("build", key(c)).putString("action", action).apply();
    }
    static String verified(Context c) {
        String current = key(c);
        if (current.isEmpty() || !current.equals(preferences(c).getString("build", ""))) return "";
        return preferences(c).getString("action", "");
    }

    static Intent candidate(Context c, String action, Uri uri) {
        if (!Objects.equals(action, Intent.ACTION_SEND) && !Objects.equals(action, Intent.ACTION_VIEW)) return null;
        String mime = c.getContentResolver().getType(uri);
        if (!"image/jpeg".equalsIgnoreCase(mime)) return null;
        Intent i = handoff(action, uri, mime);
        return i.resolveActivity(c.getPackageManager()) == null ? null : i;
    }
}
