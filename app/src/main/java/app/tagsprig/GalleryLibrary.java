package app.tagsprig;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class GalleryLibrary implements AutoCloseable {
    static final class Photo {
        Uri uri, original;
        String localId, originalKey;
        String name, searchName, stamp, annotationKey;
        volatile String annotation = "";
        int width, height;
        long time, shelfTime;
        boolean screenshot, document, sourceUnavailable;
        volatile PhotoFeatures features;
    }

    interface Listener {
        void onPhotos(List<Photo> photos, int pending);
        void onProgress(int remaining, int failed);
        void onError();
    }

    private final Context context;
    private final ContentResolver resolver;
    private final FeatureCache cache;
    private final android.content.SharedPreferences annotations, visits;
    final SemanticModel model;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;

    GalleryLibrary(Context context) {
        this.context = context.getApplicationContext();
        resolver = context.getContentResolver();
        cache = new FeatureCache(this.context);
        model = new SemanticModel(this.context);
        visits = context.getSharedPreferences("recent-photo-visits", Context.MODE_PRIVATE);
        annotations = context.getSharedPreferences("photo-keywords", Context.MODE_PRIVATE);
    }

    void cancel() { generation++; }

    void recordVisit(Photo p) {
        Map<String,?> previous = visits.getAll();
        android.content.SharedPreferences.Editor update = visits.edit();
        if (!previous.containsKey(p.annotationKey) && previous.size() >= 100) {
            String oldest = java.util.Collections.min(previous.keySet(),
                    (a,b) -> Long.compare((long)previous.get(a), (long)previous.get(b)));
            update.remove(oldest);
        }
        update.putLong(p.annotationKey, System.currentTimeMillis()).apply();
    }

    void load(GallerySection section, Listener listener) { load(section, true, listener); }

    void load(GallerySection section, boolean readMedia, Listener listener) {
        int ticket = ++generation;
        worker.execute(() -> {
            if (generation != ticket) return;
            try {
                boolean index = section == GallerySection.PHOTOS;
                boolean trashed = section == GallerySection.TRASH;
                Map<String, FeatureCache.Entry> saved = index ? cache.load() : java.util.Collections.emptyMap();
                List<Photo> photos = new ArrayList<>(), missing = new ArrayList<>();
                LocalPhotos local = LocalPhotos.get(context);
                if (trashed) local.reconcile();
                List<Photo> privatePhotos = local.list(trashed ? LocalPhotos.BIN : LocalPhotos.ALBUM);
                if (trashed) privatePhotos.addAll(local.list(LocalPhotos.UNAVAILABLE));
                java.util.Set<String> recoveryKeys = new java.util.HashSet<>();
                for (Photo p : privatePhotos) {
                    if (trashed && p.originalKey != null) recoveryKeys.add(p.originalKey);
                    if (section == GallerySection.RECENT) {
                        p.shelfTime = visits.getLong(p.annotationKey, 0);
                        if (p.shelfTime == 0) continue;
                    }
                    if (index) indexPhoto(p, saved, missing);
                    photos.add(p);
                }
                Map<String, String> versions = new HashMap<>();
                String[] columns = {"_id", "_display_name", "relative_path", "datetaken", "date_added",
                        "volume_name", "bucket_display_name", "generation_modified", "_size", "width", "height", "generation_added", "date_expires"};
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
                        String volume = c.getString(5);
                        p.uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(volume), c.getLong(0));
                        p.name = c.isNull(1) ? "" : c.getString(1);
                        p.searchName = PhotoQuery.normalize(p.name);
                        String path = (p.name + " " + c.getString(2) + " " + c.getString(6)).toLowerCase(Locale.ROOT);
                        p.screenshot = path.contains("screenshot") || path.contains("screen shot") || path.contains("screen_shot")
                                || path.contains("截图") || path.contains("截屏");
                        p.time = c.getLong(3) > 0 ? c.getLong(3) : c.getLong(4) * 1000L;
                        String version = versions.computeIfAbsent(volume, v -> MediaStore.getVersion(context, v));
                        p.width = c.getInt(9);
                        p.height = c.getInt(10);
                        p.annotationKey = p.uri + "/" + version + "/" + c.getLong(11);
                        if (!index) {
                            p.shelfTime = trashed ? c.getLong(12) * 1000L : visits.getLong(p.annotationKey, 0);
                            boolean backedUp = trashed && recoveryKeys.contains(p.annotationKey);
                            if (!backedUp && (trashed || p.shelfTime > 0)) photos.add(p);
                            continue;
                        }

                        p.stamp = PhotoAnalyzer.MODEL_REVISION + "/" + version + "/" + c.getLong(7) + "/" + c.getLong(8);
                        indexPhoto(p, saved, missing);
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
                            if (hidden.contains(p.annotationKey)) continue;
                            if (!mediaIds.isEmpty() && "com.android.externalstorage.documents".equals(p.uri.getAuthority())) {
                                try {
                                    Uri equivalent = MediaStore.getMediaUri(context, p.uri);
                                    if (equivalent != null && mediaIds.contains(MediaStore.getVolumeName(equivalent) + "/" + equivalent.getLastPathSegment())) continue;
                                } catch (RuntimeException ignored) { /* Keep the directly granted document. */ }
                            }
                            if (index) indexPhoto(p, saved, missing);
                            else if ((p.shelfTime = visits.getLong(p.annotationKey, 0)) == 0) continue;
                            photos.add(p);
                        }
                    } catch (RuntimeException ex) { if (photos.isEmpty()) throw ex; }
                }
                if (generation != ticket) return;
                if (index) cache.remove(saved.keySet());
                photos.sort((a,b) -> index ? Long.compare(b.time, a.time) : Long.compare(b.shelfTime, a.shelfTime));
                int total = missing.size();
                main.post(() -> { if (generation == ticket) listener.onPhotos(photos, total); });
                if (total > 0) analyze(missing, ticket, listener);
            } catch (RuntimeException ex) {
                main.post(() -> { if (generation == ticket) listener.onError(); });
            }
        });
    }

    private void indexPhoto(Photo p, Map<String, FeatureCache.Entry> saved, List<Photo> missing) {
        p.annotation = annotations.getString(p.annotationKey, "");
        FeatureCache.Entry entry = saved.remove(p.uri.toString());
        if (entry != null && p.stamp.equals(entry.stamp)) p.features = entry.features;
        else missing.add(p);
    }

    private void analyze(List<Photo> photos, int ticket, Listener listener) {
        photos.sort((a,b) -> Long.compare(b.time, a.time));
        try (PhotoAnalyzer analyzer = new PhotoAnalyzer(model)) {
            Map<Photo, PhotoFeatures> batch = new HashMap<>();
            int failures = 0;
            long last = 0;
            for (int i = 0; i < photos.size(); i++) {
                if (generation != ticket) return;
                Photo p = photos.get(i);
                try {
                    PhotoFeatures f = analyzer.read(resolver, p.uri);
                    if (generation != ticket) return;
                    if (f.complete) cache.put(p.uri.toString(), p.stamp, f);
                    else failures++;
                    batch.put(p, f);
                } catch (IOException | RuntimeException ex) { failures++; }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); return; }
                int remaining = photos.size() - i - 1;
                if (remaining == 0 || SystemClock.elapsedRealtime() - last >= 400) {
                    Map<Photo, PhotoFeatures> ready = batch;
                    batch = new HashMap<>();
                    int failed = failures;
                    main.post(() -> {
                        if (generation != ticket) return;
                        ready.forEach((photo, features) -> photo.features = features);
                        listener.onProgress(remaining, failed);
                    });
                    last = SystemClock.elapsedRealtime();
                }
            }
        }
    }

    void annotate(Photo photo, String value) {
        android.content.SharedPreferences.Editor edit = annotations.edit();
        if (value.isEmpty()) edit.remove(photo.annotationKey);
        else edit.putString(photo.annotationKey, value);
        edit.apply();
        photo.annotation = value;
    }

    public void close() {
        cancel();
        worker.execute(cache::close);
        worker.execute(model::close);
        worker.shutdown();
    }
}
