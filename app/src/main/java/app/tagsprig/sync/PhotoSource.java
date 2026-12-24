package app.tagsprig.sync;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A source is the contributing app and output directory on a specific volume.
 * Never infer ownership from a filename or send an unattributed camera picture. */
final class PhotoSource {
    final String volume, owner, path;
    final Uri key;
    private static final String SCHEME = "tagsprig";
    private static final String AUTHORITY = "source";

    PhotoSource(String volume, String owner, String path) {
        this.volume = volume;
        this.owner = owner;
        this.path = path;
        key = new Uri.Builder().scheme(SCHEME).authority(AUTHORITY)
                .appendPath(volume).appendPath(owner).appendPath(path).build();
    }

    static boolean isSource(Uri uri) {
        return SCHEME.equals(uri.getScheme()) && AUTHORITY.equals(uri.getAuthority())
                && uri.getPathSegments().size() == 3;
    }

    static PhotoSource from(Uri uri) {
        if (!isSource(uri)) throw new IllegalArgumentException();
        List<String> parts = uri.getPathSegments();
        return new PhotoSource(parts.get(0),parts.get(1),parts.get(2));
    }

    String label(Context context) {
        PackageManager pm = context.getPackageManager();
        String app = owner;
        try { app = pm.getApplicationLabel(pm.getApplicationInfo(owner,0)).toString(); }
        catch (PackageManager.NameNotFoundException ignored) { }
        return app + "  ·  " + path;
    }

    static boolean canRead(Context c) {
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    // One representative photo per recent source, queried only when opening the chooser.
    static Map<Uri,PhotoSource> recent(Context context) {
        Map<Uri,PhotoSource> result = new LinkedHashMap<>();
        java.util.Set<Uri> unique = new java.util.HashSet<>();
        Bundle options = new Bundle();
        options.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS,new String[]{"date_added","_id"});
        options.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION,ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
        options.putInt(ContentResolver.QUERY_ARG_LIMIT,200);
        String[] columns = {"_id","volume_name","owner_package_name","relative_path","mime_type"};
        try (Cursor rows = context.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                columns,options,null)) {
            if (rows == null) return result;
            while (result.size() < 16 && rows.moveToNext()) {
                String volume = rows.getString(1), owner = rows.getString(2), path = rows.getString(3);
                if (volume == null || owner == null || owner.isEmpty() || path == null || path.isEmpty()
                        || !supported(rows.getString(4))) continue;
                PhotoSource source = new PhotoSource(volume,owner,path);
                if (unique.add(source.key)) result.put(ContentUris.withAppendedId(
                        MediaStore.Images.Media.getContentUri(volume),rows.getLong(0)),source);
            }
        }
        return result;
    }

    static boolean supported(String mime) {
        return "image/jpeg".equals(mime) || "image/png".equals(mime) || "image/webp".equals(mime)
                || "image/heic".equals(mime) || "image/heif".equals(mime) || "image/avif".equals(mime);
    }

    void start(Context c, SharedPreferences seen) throws IOException {
        if (!canRead(c)) throw new SecurityException();
        String version = MediaStore.getVersion(c,volume);
        long start = MediaStore.getGeneration(c,volume);
        if (version == null || !seen.edit().clear().putString("@tree",key.toString())
                .putString("@volume",version).putLong("@start",start).commit()) throw new IOException();
    }

    boolean matches(String contributor, String directory, String mime, long added, long start) {
        return owner.equals(contributor) && path.equals(directory) && supported(mime) && start >= 0 && added > start;
    }

    List<ExportSync.Entry> sinceStart(Context c, SharedPreferences seen) {
        long start = seen.getLong("@start",-1);
        String version = seen.getString("@volume",null);
        if (!canRead(c) || start < 0 || version == null ||
                !version.equals(MediaStore.getVersion(c,volume))) throw new SecurityException();
        Uri images = MediaStore.Images.Media.getContentUri(volume);
        List<ExportSync.Entry> items = new ArrayList<>();
        String[] columns = {"_id","owner_package_name","relative_path","mime_type",
                "generation_added","_size","date_modified","generation_modified"};
        // Some providers expose ownership in returned rows but omit matching rows
        // when owner_package_name is in the predicate. Check it before opening any file.
        String selection = "generation_added > ? AND relative_path = ? AND is_pending = 0 AND is_trashed = 0";
        String[] args = {Long.toString(start),path};
        try (Cursor rows = c.getContentResolver().query(images,columns,selection,args,null)) {
            if (rows == null) throw new IllegalStateException();
            while (rows.moveToNext()) {
                if (!matches(rows.getString(1),rows.getString(2),rows.getString(3),rows.getLong(4),start)) continue;
                items.add(new ExportSync.Entry(ContentUris.withAppendedId(images,rows.getLong(0)),rows.getLong(5),
                        rows.getLong(6)*1000L,rows.getLong(7)));
            }
        }
        if (!version.equals(MediaStore.getVersion(c,volume))) throw new SecurityException();
        return items;
    }
}
