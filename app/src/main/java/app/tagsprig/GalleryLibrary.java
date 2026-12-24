package app.tagsprig;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class GalleryLibrary implements AutoCloseable {
    static final class Photo {
        Uri uri, original;
        String localId, originalKey;
        String name, identity;
        int width, height;
        long time, shelfTime, bytes;
        String folder = "本机导入";
        boolean document, sourceUnavailable, video;
        long modified, generation;
    }

    interface Listener {
        void onPhotos(List<Photo> photos);
        void onError();
    }

    private final Context context;
    private final ContentResolver resolver;
    private final android.content.SharedPreferences visits;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;

    GalleryLibrary(Context context) {
        this.context = context.getApplicationContext();
        resolver = context.getContentResolver();
        visits = context.getSharedPreferences("recent-photo-visits", Context.MODE_PRIVATE);
    }

    void cancel() { generation++; }

    void recordVisit(Photo p) {
        Map<String,?> previous = visits.getAll();
        android.content.SharedPreferences.Editor update = visits.edit();
        if (!previous.containsKey(p.identity) && previous.size() >= 100) {
            String oldest = java.util.Collections.min(previous.keySet(),
                    (a,b) -> Long.compare((long)previous.get(a), (long)previous.get(b)));
            update.remove(oldest);
        }
        update.putLong(p.identity, System.currentTimeMillis()).apply();
    }

    void load(GallerySection section, Listener listener) { load(section, true, listener); }

    void load(GallerySection section, boolean readMedia, Listener listener) {
        int ticket = ++generation;
        worker.execute(() -> {
            if (generation != ticket) return;
            try {
                boolean browsing = section == GallerySection.PHOTOS;
                boolean trashed = section == GallerySection.TRASH;
                List<Photo> photos = new ArrayList<>();
                LocalPhotos local = LocalPhotos.get(context);
                if (trashed) local.reconcile();
                List<Photo> privatePhotos = local.list(trashed ? LocalPhotos.BIN : LocalPhotos.ALBUM);
                if (trashed) privatePhotos.addAll(local.list(LocalPhotos.UNAVAILABLE));
                java.util.Set<String> recoveryKeys = new java.util.HashSet<>();
                for (Photo p : privatePhotos) {
                    if (trashed && p.originalKey != null) recoveryKeys.add(p.originalKey);
                    if (section == GallerySection.RECENT) {
                        p.shelfTime = visits.getLong(p.identity, 0);
                        if (p.shelfTime == 0) continue;
                    }
                    photos.add(p);
                }
                Map<String, String> versions = new HashMap<>();
                String[] columns = {"_id", "_display_name", "datetaken", "date_added",
                        "volume_name", "width", "height", "generation_added", "date_expires",
                        "relative_path", "_size", "orientation", "date_modified", "generation_modified"};
                Bundle options = new Bundle();
                options.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, trashed ? MediaStore.MATCH_ONLY : MediaStore.MATCH_EXCLUDE);
                options.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE);
                if (section == GallerySection.RECENT) {
                    List<String> ids = new ArrayList<>();
                    for (String key : visits.getAll().keySet()) {
                        // Identity uses the item's URI followed by its volume version and generation.
                        List<String> parts = Uri.parse(key).getPathSegments();
                        if ("media".equals(Uri.parse(key).getAuthority()) && parts.size() >= 6) ids.add(parts.get(3));
                    }
                    if (ids.isEmpty()) ids.add("-1");
                    String slots = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
                    options.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "_id IN (" + slots + ")");
                    options.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, ids.toArray(new String[0]));
                }
                if (readMedia) try (Cursor c = resolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, options, null)) {
                    if (c == null) throw new IllegalStateException();
                    while (c.moveToNext()) {
                        if (generation != ticket) return;
                        Photo p = new Photo();
                        String volume = c.getString(4);
                        p.uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(volume), c.getLong(0));
                        p.name = c.isNull(1) ? "" : c.getString(1);
                        p.time = c.getLong(2) > 0 ? c.getLong(2) : c.getLong(3) * 1000L;
                        String version = versions.computeIfAbsent(volume, v -> MediaStore.getVersion(context, v));
                        p.width = c.getInt(5);
                        p.height = c.getInt(6);
                        p.folder = c.isNull(9) ? "系统相册" : c.getString(9);
                        p.bytes = c.getLong(10);
                        p.modified = c.getLong(12) * 1000L;
                        p.generation = c.getLong(13);
                        if (c.getInt(11) % 180 != 0) {
                            p.width = c.getInt(6);
                            p.height = c.getInt(5);
                        }
                        p.identity = p.uri + "/" + version + "/" + c.getLong(7);
                        if (!browsing) {
                            p.shelfTime = trashed ? c.getLong(8) * 1000L : visits.getLong(p.identity, 0);
                            boolean backedUp = trashed && recoveryKeys.contains(p.identity);
                            if (!backedUp && (trashed || p.shelfTime > 0)) photos.add(p);
                            continue;
                        }

                        photos.add(p);
                    }
                } catch (RuntimeException ex) {
                    if (photos.isEmpty() && (trashed || PhotoFolder.current(context) == null)) throw ex;
                }
                Uri tree = PhotoFolder.current(context);
                if (tree != null && !trashed) {
                    java.util.Set<String> hidden = new java.util.HashSet<>();
                    for (Photo p : local.list(LocalPhotos.BIN)) hidden.add(p.originalKey);
                    java.util.Set<String> mediaIds = new java.util.HashSet<>();
                    for (Photo p : photos) if ("media".equals(p.uri.getAuthority()))
                        mediaIds.add(MediaStore.getVolumeName(p.uri) + "/" + p.uri.getLastPathSegment());
                    try {
                        for (Photo p : PhotoFolder.read(context, tree, () -> generation != ticket)) {
                            if (hidden.contains(p.identity)) continue;
                            if (!mediaIds.isEmpty() && "com.android.externalstorage.documents".equals(p.uri.getAuthority())) {
                                try {
                                    Uri equivalent = MediaStore.getMediaUri(context, p.uri);
                                    if (equivalent != null && mediaIds.contains(MediaStore.getVolumeName(equivalent) + "/" + equivalent.getLastPathSegment())) continue;
                                } catch (RuntimeException ignored) { /* Keep the directly granted document. */ }
                            }
                            if (!browsing && (p.shelfTime = visits.getLong(p.identity, 0)) == 0) continue;
                            photos.add(p);
                        }
                    } catch (RuntimeException ex) { if (photos.isEmpty()) throw ex; }
                }
                if (generation != ticket) return;
                photos.sort((a,b) -> browsing ? Long.compare(b.time, a.time) : Long.compare(b.shelfTime, a.shelfTime));
                main.post(() -> { if (generation == ticket) listener.onPhotos(photos); });
            } catch (RuntimeException ex) {
                main.post(() -> { if (generation == ticket) listener.onError(); });
            }
        });
    }

    public void close() {
        cancel();
        worker.shutdown();
    }
}
