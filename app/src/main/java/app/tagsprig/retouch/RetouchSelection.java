package app.tagsprig.retouch;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

final class RetouchSelection {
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

    static boolean validBatch(ArrayList<Uri> items, Uri reference) {
        return reference != null && items != null && !items.isEmpty() && items.size() <= 10
                && !items.contains(reference) && !items.contains(null) && new LinkedHashSet<>(items).size() == items.size();
    }
}
