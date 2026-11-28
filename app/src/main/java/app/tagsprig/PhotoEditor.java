package app.tagsprig;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import java.util.*;

final class PhotoEditor {
    static final String[] ACTIONS = {Intent.ACTION_EDIT, Intent.ACTION_SEND, Intent.ACTION_VIEW};
    final ComponentName component;
    final String action, label;

    PhotoEditor(ComponentName component, String action, String label) {
        this.component = component;
        this.action = action;
        this.label = label;
    }

    static Intent handoff(String action, Uri uri, String mime) {
        Intent intent = new Intent(action);
        if (Intent.ACTION_SEND.equals(action)) intent.setType(mime).putExtra(Intent.EXTRA_STREAM, uri);
        else intent.setDataAndType(uri, mime);
        intent.setClipData(ClipData.newRawUri("photo", uri));
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    String key() { return action + "/" + component.flattenToString(); }

    Intent open(Uri uri, String mime) { return handoff(action, uri, mime).setComponent(component); }

    static List<PhotoEditor> available(Context c, Uri uri, String mime) {
        List<PhotoEditor> routes = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        if (mime == null || !mime.startsWith("image/")) return routes;
        for (String action : ACTIONS) {
            Intent probe = handoff(action, uri, mime);
            for (ResolveInfo match : pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)) {
                ActivityInfo info = match.activityInfo;
                if (!info.exported || c.getPackageName().equals(info.packageName)) continue;
                if (info.permission != null && c.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED) continue;
                String mode = Intent.ACTION_EDIT.equals(action) ? "编辑" : Intent.ACTION_SEND.equals(action) ? "分享" : "查看";
                routes.add(new PhotoEditor(new ComponentName(info.packageName, info.name), action,
                        match.loadLabel(pm) + " · " + mode));
            }
        }
        return routes;
    }

    static String imageType(Context c, Uri uri) {
        String mime = c.getContentResolver().getType(uri);
        if (mime != null && mime.startsWith("image/") && !mime.equals("image/*")) return mime.toLowerCase(Locale.ROOT);
        String name = RetouchImages.name(c.getContentResolver(), uri, "");
        int dot = name.lastIndexOf('.');
        return dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

}
