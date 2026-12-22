package app.tagsprig;

import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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
    @Test public void galleryIsTheOnlyLauncherAndDoesNotRequestCameraAccess() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("app.tagsprig", app.getPackageName());
        PackageManager pm = app.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(app.getPackageName());
        List<ResolveInfo> entries = pm.queryIntentActivities(launcher, 0);
        assertEquals(1, entries.size());
        assertEquals(GalleryActivity.class.getName(), entries.get(0).activityInfo.name);
        String[] permissions = pm.getPackageInfo(app.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
        assertFalse(java.util.Arrays.asList(permissions).contains(android.Manifest.permission.CAMERA));
    }

    @Test public void unavailableOriginalHasAViewableRecoveryCopyWithoutConfirmingDeletion() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        LocalPhotos store = LocalPhotos.get(context);
        java.io.File input = java.io.File.createTempFile("external-", ".jpg", context.getCacheDir());
        String id = null;
        try {
            try (java.io.InputStream asset = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("formal-portrait.jpg")) {
                java.nio.file.Files.copy(asset, input.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            GalleryLibrary.Photo photo = new GalleryLibrary.Photo();
            photo.uri = Uri.fromFile(input);
            photo.name = input.getName();
            photo.identity = "test-generation";
            byte[] before = java.nio.file.Files.readAllBytes(input.toPath());
            id = store.copy(photo.uri, photo);
            store.move(id, LocalPhotos.EXTERNAL);
            assertTrue(input.delete());
            String expectedId = id;
            GalleryLibrary.Photo saved = store.list(LocalPhotos.EXTERNAL).stream().filter(p -> expectedId.equals(p.localId)).findFirst().get();
            assertEquals(-1, store.originalState(saved));
            store.move(id, LocalPhotos.UNAVAILABLE);
            store.reconcile();
            assertTrue(store.list(LocalPhotos.UNAVAILABLE).stream().anyMatch(p -> expectedId.equals(p.localId) && p.sourceUnavailable));
            Uri shared = androidx.core.content.FileProvider.getUriForFile(context, context.getPackageName() + ".photos",
                    new java.io.File(saved.uri.getPath()), saved.name);
            assertEquals("image/jpeg", context.getContentResolver().getType(shared));
            try (java.io.InputStream in = context.getContentResolver().openInputStream(shared)) {
                assertNotNull(in);
                assertEquals(before[0] & 255, in.read());
            }
            store.move(id, LocalPhotos.ALBUM);
            assertArrayEquals(before, java.nio.file.Files.readAllBytes(new java.io.File(saved.uri.getPath()).toPath()));
        } finally { store.discard(id); input.delete(); }
    }
    @Test public void importedImageSurvivesSourceLossWithoutGalleryPermission() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.io.File input = java.io.File.createTempFile("picked-", ".jpg", context.getCacheDir());
        LocalPhotos local = LocalPhotos.get(context);
        GalleryLibrary library = new GalleryLibrary(context);
        String id = null;
        try {
            try (java.io.InputStream asset = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("formal-portrait.jpg")) {
                java.nio.file.Files.copy(asset, input.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            byte[] original = java.nio.file.Files.readAllBytes(input.toPath());
            id = local.copy(Uri.fromFile(input), null);
            assertEquals(id, local.copy(Uri.fromFile(input), null));
            assertTrue(input.delete());
            String expectedId = id;
            GalleryLibrary.Photo p = local.list(LocalPhotos.ALBUM).stream().filter(photo -> expectedId.equals(photo.localId)).findFirst().get();
            library.recordVisit(p);
            assertEquals(1, count(library, GallerySection.RECENT, p.uri, false));
            local.move(id, LocalPhotos.BIN);
            assertEquals(0, count(library, GallerySection.RECENT, p.uri, false));
            assertEquals(1, count(library, GallerySection.TRASH, p.uri, false));
            local.move(id, LocalPhotos.ALBUM);
            assertEquals(1, count(library, GallerySection.PHOTOS, p.uri, false));
            assertEquals(0, count(library, GallerySection.TRASH, p.uri, false));
            assertArrayEquals(original, java.nio.file.Files.readAllBytes(new java.io.File(p.uri.getPath()).toPath()));
        } finally { library.close(); local.discard(id); input.delete(); }
    }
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
                visited.identity = uri + "/" + MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL_PRIMARY) + "/" + c.getLong(0);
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
            if (visited.identity != null) context.getSharedPreferences("recent-photo-visits", Context.MODE_PRIVATE)
                    .edit().remove(visited.identity).apply();
            resolver.delete(uri, null, null);
        }
    }

    private long count(GalleryLibrary library, GallerySection section, Uri uri) throws Exception {
        return count(library, section, uri, true);
    }

    private long count(GalleryLibrary library, GallerySection section, Uri uri, boolean media) throws Exception {
        CompletableFuture<List<GalleryLibrary.Photo>> result = new CompletableFuture<>();
        library.load(section, media, new GalleryLibrary.Listener() {
            public void onPhotos(List<GalleryLibrary.Photo> photos) { result.complete(photos); }
            public void onError() { result.completeExceptionally(new IllegalStateException("MediaStore query failed")); }
        });
        return result.get(10, TimeUnit.SECONDS).stream().filter(p -> p.uri.equals(uri)).count();
    }
}
