package app.tagsprig;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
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
        Uri uri;
        String name, searchName, stamp, annotationKey;
        volatile String annotation = "";
        int width, height;
        long time;
        boolean screenshot;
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
    private final android.content.SharedPreferences annotations;
    final SemanticModel model;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;

    GalleryLibrary(Context context) {
        this.context = context.getApplicationContext();
        resolver = context.getContentResolver();
        cache = new FeatureCache(this.context);
        model = new SemanticModel(this.context);
        annotations = context.getSharedPreferences("photo-keywords", Context.MODE_PRIVATE);
    }

    void cancel() { generation++; }

    void clearCache() {
        worker.execute(() -> cache.getWritableDatabase().delete("features", null, null));
    }

    void load(Listener listener) {
        int ticket = ++generation;
        worker.execute(() -> {
            if (generation != ticket) return;
            try {
                Map<String, FeatureCache.Entry> saved = cache.load();
                List<Photo> photos = new ArrayList<>(), missing = new ArrayList<>();
                Map<String, String> versions = new HashMap<>();
                String[] columns = {"_id", "_display_name", "relative_path", "datetaken", "date_added",
                        "volume_name", "bucket_display_name", "generation_modified", "_size", "width", "height", "generation_added"};
                try (Cursor c = resolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns,
                        "is_trashed=0 AND is_pending=0", null, null)) {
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
                        p.annotation = annotations.getString(p.annotationKey, "");
                        p.stamp = PhotoAnalyzer.MODEL_REVISION + "/" + version + "/" + c.getLong(7) + "/" + c.getLong(8);
                        FeatureCache.Entry entry = saved.remove(p.uri.toString());
                        if (entry != null && p.stamp.equals(entry.stamp)) p.features = entry.features;
                        else missing.add(p);
                        photos.add(p);
                    }
                }
                if (generation != ticket) return;
                cache.remove(saved.keySet());
                photos.sort((a,b) -> Long.compare(b.time, a.time));
                int total = missing.size();
                main.post(() -> { if (generation == ticket) listener.onPhotos(photos, total); });
                if (total > 0) analyze(missing, ticket, listener);
            } catch (RuntimeException ex) {
                main.post(() -> { if (generation == ticket) listener.onError(); });
            }
        });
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
