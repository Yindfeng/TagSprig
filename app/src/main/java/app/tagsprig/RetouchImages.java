package app.tagsprig;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

final class RetouchImages {
    /** Order is significant: the first URI is the reference, followed by the manual queue. */
    static ArrayList<Uri> lastSelection(Context c) {
        ArrayList<Uri> saved = storedUris(c);
        LinkedHashSet<Uri> readable = new LinkedHashSet<>();
        for (UriPermission grant : c.getContentResolver().getPersistedUriPermissions())
            if (grant.isReadPermission()) readable.add(grant.getUri());
        if (!saved.isEmpty() && !readable.contains(saved.get(0))) saved.clear();
        saved.retainAll(readable);
        return saved;
    }

    private static ArrayList<Uri> storedUris(Context c) {
        ArrayList<Uri> saved = new ArrayList<>();
        try {
            JSONArray entries = new JSONArray(c.getSharedPreferences("retouch-selection", 0).getString("uris", "[]"));
            for (int i = 0; i < entries.length(); i++) saved.add(Uri.parse(entries.getString(i)));
        } catch (JSONException ignored) { saved.clear(); }
        return saved;
    }

    static void remember(Context c, Uri ref, List<Uri> batch) {
        SharedPreferences prefs = c.getSharedPreferences("retouch-selection", 0);
        ArrayList<Uri> previous = storedUris(c);
        ArrayList<Uri> current = new ArrayList<>();
        if (ref != null) { current.add(ref); current.addAll(batch); }
        JSONArray stored = new JSONArray();
        for (Uri uri : current) {
            try {
                c.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                stored.put(uri.toString());
            } catch (SecurityException unsupported) { if (uri.equals(ref)) break; }
        }
        prefs.edit().putString("uris", stored.toString()).apply();
        previous.removeAll(current);
        for (Uri uri : previous) try {
            c.getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { }
    }

    static ArrayList<Uri> selection(Intent data) {
        LinkedHashSet<Uri> unique = new LinkedHashSet<>();
        if (data != null) {
            if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++)
                unique.add(data.getClipData().getItemAt(i).getUri());
            unique.add(data.getData());
        }
        unique.removeIf(uri -> uri == null || !"content".equals(uri.getScheme()));
        return new ArrayList<>(unique);
    }

    static boolean validBatch(ArrayList<Uri> items, Uri reference) {
        return reference != null && items != null && items.size() >= 3 && items.size() <= 5
                && !items.contains(reference) && !items.contains(null) && new LinkedHashSet<>(items).size() == items.size();
    }

    static Bitmap preview(Context context, Uri uri, int edge) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri), (decoder, info, source) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float scale = Math.min(1f, edge / (float) Math.max(w, h));
            decoder.setTargetSize(Math.max(1, Math.round(scale * w)), Math.max(1, Math.round(scale * h)));
        });
    }

    static String name(ContentResolver resolver, Uri uri, String fallback) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) { }
        return fallback;
    }
}
