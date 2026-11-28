package app.tagsprig;

import android.Manifest;
import android.app.Instrumentation;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.recyclerview.widget.RecyclerView;
import org.junit.Test;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

public class GallerySearchTest {
    private final Instrumentation device = InstrumentationRegistry.getInstrumentation();
    private final Context target = device.getTargetContext();

    @Test public void searchesIndexedMediaFromTheHomeScreenAndIntersectsTime() throws Exception {
        String marker = UUID.randomUUID().toString();
        ContentValues row = new ContentValues();
        row.put(MediaStore.Images.Media.DISPLAY_NAME, marker + ".jpg");
        row.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        row.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/TagSprigTest");
        row.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        row.put(MediaStore.Images.Media.IS_PENDING, 1);
        ContentResolver resolver = target.getContentResolver();
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, row);
        assertNotNull(uri);
        SharedPreferences prefs = target.getSharedPreferences("gallery", Context.MODE_PRIVATE);
        String previous = prefs.getString("query", null);
        int days = prefs.getInt("days", 0), kind = prefs.getInt("kind", 0);
        GalleryActivity activity = null;
        try {
            try (InputStream in = device.getContext().getAssets().open("17158274118_00ec99a23c.jpg");
                 OutputStream out = resolver.openOutputStream(uri)) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            ContentValues publish = new ContentValues();
            publish.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, publish, null, null);
            device.getUiAutomation().grantRuntimePermission(target.getPackageName(), Build.VERSION.SDK_INT >= 33
                    ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE);
            prefs.edit().putInt("days", 0).putInt("kind", 0).commit();
            activity = (GalleryActivity)device.startActivitySync(new Intent(target, GalleryActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            View root = activity.getWindow().getDecorView();
            EditText search = find(root, EditText.class);
            RecyclerView grid = find(root, RecyclerView.class);
            assertNotNull(search);
            assertNotNull(grid);
            device.runOnMainSync(() -> search.setText("今天 甜美系 文件名：" + marker));
            awaitCount(grid, 1);
            device.runOnMainSync(() -> search.setText("昨天 甜美系 文件名：" + marker));
            awaitCount(grid, 0);
            device.runOnMainSync(() -> search.setText("今天 玫瑰花特写 文件名：" + marker));
            awaitCount(grid, 1);
            device.runOnMainSync(() -> search.setText("昨天 玫瑰花特写 文件名：" + marker));
            awaitCount(grid, 0);
        } finally {
            if (activity != null) device.runOnMainSync(activity::finish);
            device.waitForIdleSync();
            prefs.edit().putString("query", previous).putInt("days", days).putInt("kind", kind).commit();
            resolver.delete(uri, null, null);
        }
    }

    private void awaitCount(RecyclerView grid, int count) {
        AtomicBoolean matched = new AtomicBoolean();
        long until = SystemClock.elapsedRealtime() + 30000;
        do {
            SystemClock.sleep(250);
            device.runOnMainSync(() -> matched.set(grid.getAdapter().getItemCount() == count));
            if (matched.get()) return;
        } while (SystemClock.elapsedRealtime() < until);
        fail("Expected " + count + " filtered photos");
    }

    private static <T extends View> T find(View v, Class<T> type) {
        if (type.isInstance(v)) return type.cast(v);
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i = 0; i < group.getChildCount(); i++) {
                T found = find(group.getChildAt(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }
}
