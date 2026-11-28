package app.tagsprig;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.os.Bundle;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import app.tagsprig.GalleryLibrary.Photo;

/** Original bytes stay private. Moving between shelves only changes metadata. */
final class LocalPhotos extends SQLiteOpenHelper {
    static final String ALBUM = "album", BIN = "bin", PENDING = "pending", EXTERNAL = "external";
    static final String UNAVAILABLE = "unavailable";
    static final ExecutorService transfers = Executors.newSingleThreadExecutor();
    static volatile boolean importing;
    private final Context context;
    private final File files;
    private static LocalPhotos instance;

    static synchronized LocalPhotos get(Context context) {
        if (instance == null) instance = new LocalPhotos(context.getApplicationContext());
        return instance;
    }
    private LocalPhotos(Context context) {
        super(context, "local-photos.db", null, 1);
        this.context = context;
        files = new File(context.getFilesDir(), "local-photos");
        transfers.execute(this::cleanInterruptedCopies);
    }
    private synchronized void cleanInterruptedCopies() {
        File[] entries = files.listFiles();
        if (entries == null) return;
        for (File entry : entries) {
            try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM photos WHERE id=?", new String[]{entry.getName()})) {
                if (!c.moveToFirst()) entry.delete();
            }
        }
    }
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE photos(id TEXT PRIMARY KEY, shelf TEXT NOT NULL, source TEXT, originKey TEXT, name TEXT, taken INTEGER, width INTEGER, height INTEGER, changed INTEGER)");
    }
    public void onUpgrade(SQLiteDatabase db, int from, int to) { throw new IllegalStateException(); }

    // Register only after every byte and the image header have been read successfully.
    synchronized String copy(Uri uri, Photo original) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        if (original == null) {
            try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM photos WHERE source=? AND originKey IS NULL AND shelf=?", new String[]{uri.toString(), ALBUM})) {
                if (c.moveToFirst()) return c.getString(0);
            }
        }
        try (InputStream in = resolver.openInputStream(uri)) {
            return copyFrom(uri, original, in);
        }
    }

    synchronized String copyFrom(Uri uri, Photo original, InputStream in) throws IOException {
        if (in == null) throw new IOException("Source unavailable");
        ContentResolver resolver = context.getContentResolver();
        if (!files.isDirectory() && !files.mkdirs()) throw new IOException("Storage unavailable");
        String id = UUID.randomUUID().toString();
        File file = new File(files, id);
        boolean recorded = false;
        try {
            try (FileOutputStream out = new FileOutputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                out.getFD().sync();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Unsupported image");
            long now = System.currentTimeMillis();
            ContentValues v = new ContentValues();
            v.put("id", id);
            v.put("source", uri.toString());
            v.put("shelf", original == null ? ALBUM : PENDING);
            v.put("originKey", original == null ? null : original.annotationKey);
            v.put("name", original == null ? RetouchImages.name(resolver, uri, "导入的照片") : original.name);
            v.put("taken", original == null ? documentTime(resolver, uri, now) : original.time);
            v.put("changed", now);
            v.put("width", bounds.outWidth);
            v.put("height", bounds.outHeight);
            getWritableDatabase().insertOrThrow("photos", null, v);
            recorded = true;
            return id;
        } finally { if (!recorded) file.delete(); }
    }
    private long documentTime(ContentResolver resolver, Uri uri, long fallback) {
        try (Cursor c = resolver.query(uri, new String[]{DocumentsContract.Document.COLUMN_LAST_MODIFIED}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getLong(0) > 0) return c.getLong(0);
        } catch (RuntimeException ignored) { }
        return fallback;
    }
    void move(String id, String shelf) {
        ContentValues v = new ContentValues();
        v.put("shelf", shelf);
        v.put("changed", System.currentTimeMillis());
        if (ALBUM.equals(shelf)) v.putNull("originKey");
        if (getWritableDatabase().update("photos", v, "id=?", new String[]{id}) != 1)
            throw new IllegalStateException("Photo no longer exists");
    }
    void discard(String id) {
        if (id == null) return;
        File image = new File(files, id);
        if (!image.exists() || image.delete()) getWritableDatabase().delete("photos", "id=?", new String[]{id});
    }
    // Only target the same MediaStore generation; an ID can be reused on removable media.
    int originalState(Photo p) {
        if (p.original == null) return -1;
        if (p.originalKey.startsWith("tree:")) {
            try (android.os.ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(p.original, "r")) {
                return fd != null ? 0 : -1;
            } catch (IOException | RuntimeException unavailable) { return -1; }
        }
        Bundle options = new Bundle();
        options.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        try (Cursor c = context.getContentResolver().query(p.original,
                new String[]{"is_trashed","generation_added","volume_name"}, options, null)) {
            if (c != null && c.moveToFirst()) {
                String key = p.original + "/" + MediaStore.getVersion(context, c.getString(2)) + "/" + c.getLong(1);
                if (key.equals(p.originalKey)) return c.getInt(0);
            }
        } catch (RuntimeException ignored) { }
        return -1;
    }
    void reconcile() {
        for (Photo p : list(UNAVAILABLE)) {
            int state = originalState(p);
            if (state == 0) discard(p.localId);
            else if (state == 1) move(p.localId, BIN);
        }
        for (Photo p : list(PENDING)) {
            // Allow Android to redeliver an outstanding consent result after recreation.
            if (System.currentTimeMillis() - p.shelfTime < 86400000L) continue;
            int state = originalState(p);
            if (state == 0) discard(p.localId);
            else move(p.localId, state == 1 ? BIN : UNAVAILABLE);
        }
        for (Photo p : list(BIN)) {
            if (p.original != null && !p.originalKey.startsWith("tree:") && originalState(p) == 0) discard(p.localId);
        }
    }
    List<Photo> list(String shelf) {
        List<Photo> photos = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("photos", new String[]{"id","source","originKey","name","taken","width","height","changed"},
                "shelf=?", new String[]{shelf}, null, null, null)) {
            while (c.moveToNext()) {
                Photo p = new Photo();
                p.localId = c.getString(0);
                p.sourceUnavailable = UNAVAILABLE.equals(shelf);
                p.uri = Uri.fromFile(new File(files, p.localId));
                p.original = c.isNull(2) ? null : Uri.parse(c.getString(1));
                p.originalKey = c.getString(2);
                p.annotationKey = "local/" + p.localId;
                p.name = c.getString(3);
                p.searchName = PhotoQuery.normalize(p.name);
                p.screenshot = p.searchName.contains("screenshot") || p.name.contains("截图") || p.name.contains("截屏");
                p.time = c.getLong(4);
                p.width = c.getInt(5);
                p.height = c.getInt(6);
                p.shelfTime = c.getLong(7);
                p.stamp = PhotoAnalyzer.MODEL_REVISION + "/" + p.localId;
                photos.add(p);
            }
        }
        return photos;
    }
}
