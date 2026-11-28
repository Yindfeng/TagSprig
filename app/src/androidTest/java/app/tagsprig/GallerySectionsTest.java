package app.tagsprig;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class GallerySectionsTest {
    @Test public void revisitsShowOnceAndTrashedItemsLeaveRecentUntilRestored() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "navigation-" + System.nanoTime() + ".jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        assertNotNull(uri);
        GalleryLibrary library = new GalleryLibrary(context);
        GalleryLibrary.Photo visited = new GalleryLibrary.Photo();
        try {
            try (java.io.InputStream input = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("formal-portrait.jpg");
                 java.io.OutputStream out = resolver.openOutputStream(uri)) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            assertEquals(1, resolver.update(uri, values, null, null));
            try (Cursor c = resolver.query(uri, new String[]{"generation_added"}, null, null, null)) {
                assertTrue(c != null && c.moveToFirst());
                visited.uri = uri;
                visited.annotationKey = uri + "/" + MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL_PRIMARY) + "/" + c.getLong(0);
            }
            library.recordVisit(visited);
            library.recordVisit(visited);
            assertEquals(1, count(library, GallerySection.RECENT, uri));
            values.clear();
            values.put(MediaStore.Images.Media.IS_TRASHED, 1);
            assertEquals(1, resolver.update(uri, values, null, null));
            assertEquals(0, count(library, GallerySection.RECENT, uri));
            assertEquals(1, count(library, GallerySection.TRASH, uri));
            values.put(MediaStore.Images.Media.IS_TRASHED, 0);
            assertEquals(1, resolver.update(uri, values, null, null));
            assertEquals(1, count(library, GallerySection.RECENT, uri));
            assertEquals(0, count(library, GallerySection.TRASH, uri));
        } finally {
            library.close();
            if (visited.annotationKey != null) context.getSharedPreferences("recent-photo-visits", Context.MODE_PRIVATE)
                    .edit().remove(visited.annotationKey).apply();
            resolver.delete(uri, null, null);
        }
    }

    private long count(GalleryLibrary library, GallerySection section, Uri uri) throws Exception {
        CompletableFuture<List<GalleryLibrary.Photo>> result = new CompletableFuture<>();
        library.load(section, new GalleryLibrary.Listener() {
            public void onPhotos(List<GalleryLibrary.Photo> photos, int pending) { result.complete(photos); }
            public void onProgress(int remaining, int errors) { }
            public void onError() { result.completeExceptionally(new IllegalStateException("MediaStore query failed")); }
        });
        return result.get(10, TimeUnit.SECONDS).stream().filter(p -> p.uri.equals(uri)).count();
    }
}
