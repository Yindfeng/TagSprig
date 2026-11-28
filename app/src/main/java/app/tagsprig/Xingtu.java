package app.tagsprig;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.webkit.MimeTypeMap;
import java.util.Locale;

final class Xingtu {
    static final String PACKAGE = "com.xt.retouch";
    static final String[] ACTIONS = {Intent.ACTION_EDIT, Intent.ACTION_SEND, Intent.ACTION_VIEW};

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
    static void record(Context c, String mime, String action) {
        SharedPreferences.Editor edit = preferences(c).edit().putString(key(c) + "/" + mime, action);
        if ("image/jpeg".equals(mime)) edit.putString("build", key(c)).putString("action", action);
        edit.apply();
    }
    static String verified(Context c) {
        return verified(c, "image/jpeg");
    }
    static String verified(Context c, String mime) {
        String current = key(c);
        if (preferences(c).contains(current + "/" + mime)) return preferences(c).getString(current + "/" + mime, "");
        if (!"image/jpeg".equals(mime)) return "";
        if (current.isEmpty() || !current.equals(preferences(c).getString("build", ""))) return "";
        return preferences(c).getString("action", "");
    }

    static String imageType(Context c, Uri uri) {
        String mime = c.getContentResolver().getType(uri);
        if (mime != null && mime.startsWith("image/") && !mime.equals("image/*")) return mime.toLowerCase(Locale.ROOT);
        String name = RetouchImages.name(c.getContentResolver(), uri, "");
        int dot = name.lastIndexOf('.');
        return dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    static Intent candidate(Context c, String action, Uri uri, String mime) {
        if (mime == null || !mime.startsWith("image/")) return null;
        Intent i = handoff(action, uri, mime);
        return i.resolveActivity(c.getPackageManager()) == null ? null : i;
    }
}
