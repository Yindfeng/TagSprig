package app.tagsprig;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.graphics.Bitmap;
import app.tagsprig.GalleryLibrary.Photo;
import java.time.LocalDate;
import java.util.*;
import java.util.function.BooleanSupplier;

/** A disposable cache. User rules and exclusions live separately. */
final class SmartIndex extends SQLiteOpenHelper {
    static final String NAME = "smart-evidence.db";
    private static final String MODEL = "m2";
    SmartIndex(Context c) { this(c,NAME); }
    SmartIndex(Context c,String name) { super(c,name,null,1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE evidence(id TEXT PRIMARY KEY, revision TEXT NOT NULL, eligible INTEGER NOT NULL," +
                " words TEXT, label INTEGER DEFAULT -1, score INTEGER DEFAULT 0, failed INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE state(name TEXT PRIMARY KEY)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next) {
        throw new IllegalStateException("Missing smart index migration");
    }

    static String revision(Photo p) {
        return MODEL + "/" + p.generation + "/" + p.modified + "/" + p.bytes;
    }

    // Establish an initial baseline before scheduling any old photo. Only previously
    // unseen identities and different revisions become automatic candidates.
    void reconcile(List<Photo> photos, boolean allowAuto) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            boolean active = allowAuto && android.database.DatabaseUtils.longForQuery(db,
                    "SELECT count(*) FROM state WHERE name='active'",null)>0;
            db.execSQL("CREATE TEMP TABLE IF NOT EXISTS present(id TEXT PRIMARY KEY)");
            db.execSQL("DELETE FROM present");
            try (SQLiteStatement live = db.compileStatement("INSERT OR IGNORE INTO present VALUES(?)");
                 SQLiteStatement insert = db.compileStatement(
                    "INSERT OR IGNORE INTO evidence(id,revision,eligible) VALUES(?,?,?)");
                 SQLiteStatement change = db.compileStatement(
                    "UPDATE evidence SET revision=?, eligible=?, words=NULL,label=-1,score=0,failed=0 WHERE id=? AND revision<>?")) {
                for (Photo p : photos) {
                    if (p.video) continue;
                    String v = revision(p);
                    live.bindString(1,p.identity);
                    live.execute();
                    insert.bindString(1,p.identity);
                    insert.bindString(2,v);
                    insert.bindLong(3,active ? 1 : 0);
                    insert.execute();
                    change.bindString(1,v);
                    change.bindLong(2,active ? 1 : 0);
                    change.bindString(3,p.identity);
                    change.bindString(4,v);
                    change.execute();
                }
            }
            db.execSQL("DELETE FROM evidence WHERE id NOT IN (SELECT id FROM present)");
            db.execSQL("DELETE FROM present");
            if (allowAuto) db.execSQL("INSERT OR IGNORE INTO state VALUES('active')");
            else {
                db.execSQL("DELETE FROM state");
                db.execSQL("UPDATE evidence SET eligible=0 WHERE eligible<>0");
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static final class Row {
        final SmartRule.Facts facts = new SmartRule.Facts();
        boolean eligible;
    }
    Row read(Photo p) {
        Row row = new Row();
        if (p.video) return row;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT eligible,words,label,score,failed FROM evidence WHERE id=? AND revision=?",
                new String[]{p.identity,revision(p)})) {
            if (c.moveToFirst()) {
                row.eligible = c.getInt(0)==1;
                row.facts.text = c.getString(1);
                row.facts.category = c.getInt(2);
                row.facts.confidence = c.getInt(3);
                row.facts.failed = c.getInt(4);
            }
        }
        return row;
    }

    void write(Photo photo,SmartRule.Facts facts) {
        ContentValues data = new ContentValues();
        data.put("words",facts.text);
        data.put("label",facts.category);
        data.put("score",facts.confidence);
        data.put("failed",facts.failed);
        getWritableDatabase().update("evidence",data,"id=? AND revision=?",
                new String[]{photo.identity,revision(photo)});
    }

    static int required(List<SmartRule> rules,Photo p,SmartRule.Facts facts,LocalDate today) {
        int need = 0;
        for (SmartRule rule : rules) need |= Math.max(0,rule.evaluate(p,facts,today));
        return need;
    }

    void recognize(Context context,Photo p,SmartRule.Facts facts,int need,SmartVision vision,
                   BooleanSupplier active) {
        for (int kind : new int[]{SmartRule.OCR,SmartRule.VISUAL}) {
            if ((need & kind)==0 || !active.getAsBoolean()) continue;
            Bitmap bitmap = null;
            try {
                bitmap = PickGroups.decode(context,p.uri,kind == SmartRule.OCR ? 1280 : 512);
                if (kind == SmartRule.OCR) facts.text = vision.text(bitmap);
                else vision.label(bitmap,facts);
                facts.failed &= ~kind;
            } catch (Exception | LinkageError unavailable) {
                facts.failed |= kind;
            } finally { if (bitmap != null) bitmap.recycle(); }
            write(p,facts);
        }
    }
}
