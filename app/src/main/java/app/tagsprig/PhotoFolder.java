package app.tagsprig;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.util.*;
import java.util.function.BooleanSupplier;
import app.tagsprig.GalleryLibrary.Photo;

final class PhotoFolder {
    static Uri current(Context c) {
        String path = c.getSharedPreferences("folders", 0).getString("tree", null);
        return path == null ? null : Uri.parse(path);
    }
    static void connect(Context c, Uri next) {
        Uri previous = current(c);
        if (next != null) c.getContentResolver().takePersistableUriPermission(next, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        c.getSharedPreferences("folders", 0).edit().putString("tree", next == null ? null : next.toString()).apply();
        if (previous != null && !previous.equals(next)) try {
            c.getContentResolver().releasePersistableUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { }
    }
    static List<Photo> read(Context c, Uri tree, BooleanSupplier cancelled) {
        ArrayDeque<String> directories = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        List<Photo> photos = new ArrayList<>();
        directories.add(DocumentsContract.getTreeDocumentId(tree));
        String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE};
        while (!directories.isEmpty() && !cancelled.getAsBoolean()) {
            String parent = directories.remove();
            if (!seen.add(parent)) continue;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
            try (Cursor rows = c.getContentResolver().query(children, columns, null, null, null)) {
                if (rows == null) throw new IllegalStateException("Folder unavailable");
                while (!cancelled.getAsBoolean() && rows.moveToNext()) {
                    String id = rows.getString(0), mime = rows.getString(1);
                    if (Document.MIME_TYPE_DIR.equals(mime)) { directories.add(id); continue; }
                    if (mime == null || !mime.startsWith("image/")) continue;
                    Photo p = new Photo();
                    p.document = true;
                    p.uri = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    p.annotationKey = "tree:" + p.uri;
                    p.name = rows.isNull(2) ? "照片" : rows.getString(2);
                    p.searchName = PhotoQuery.normalize(p.name);
                    p.screenshot = p.searchName.contains("screenshot") || p.name.contains("截图") || p.name.contains("截屏");
                    p.time = rows.getLong(3);
                    p.stamp = PhotoAnalyzer.MODEL_REVISION + "/" + p.time + "/" + rows.getLong(4);
                    photos.add(p);
                }
            }
        }
        return photos;
    }
}
