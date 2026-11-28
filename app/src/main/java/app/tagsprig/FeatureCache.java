package app.tagsprig;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.HashMap;
import java.util.Map;

/** Private, rebuildable index. The caller removes entries outside the current MediaStore grant. */
final class FeatureCache extends SQLiteOpenHelper {
    FeatureCache(Context context) { super(context, "photo-features.db", null, 2); }

    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE features (uri TEXT PRIMARY KEY, stamp TEXT NOT NULL, colors INTEGER, sweet INTEGER, portrait INTEGER, body TEXT)");
    }

    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE features");
        onCreate(db);
    }

    static final class Entry {
        final String stamp;
        final PhotoFeatures features;
        Entry(String stamp, PhotoFeatures features) { this.stamp = stamp; this.features = features; }
    }

    Map<String, Entry> load() {
        Map<String, Entry> entries = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT uri,stamp,colors,sweet,portrait,body FROM features", null)) {
            while (c.moveToNext()) entries.put(c.getString(0), new Entry(c.getString(1),
                    new PhotoFeatures(c.getInt(2), c.getInt(3) != 0, c.getInt(4) != 0, c.getString(5), true)));
        }
        return entries;
    }

    void remove(Iterable<String> uris) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String uri : uris) db.delete("features", "uri=?", new String[]{uri});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    void put(String uri, String stamp, PhotoFeatures f) {
        ContentValues row = new ContentValues();
        row.put("uri", uri);
        row.put("stamp", stamp);
        row.put("colors", f.colors);
        row.put("sweet", f.sweet);
        row.put("portrait", f.portrait);
        row.put("body", f.text);
        getWritableDatabase().insertWithOnConflict("features", null, row, SQLiteDatabase.CONFLICT_REPLACE);
    }
}
