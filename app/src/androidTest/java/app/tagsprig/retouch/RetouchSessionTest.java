package app.tagsprig.retouch;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class RetouchSessionTest {
    private Uri image(int id) { return Uri.parse("content://media/external/images/media/" + id); }
    @Test public void sessionComponentsAreRegisteredAndPrivate() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PackageManager pm = app.getPackageManager();
        assertFalse(pm.getActivityInfo(new ComponentName(app, RetouchActivity.class), 0).exported);
        assertFalse(pm.getActivityInfo(new ComponentName(app, ReferencePickerActivity.class), 0).exported);
        assertFalse(pm.getServiceInfo(new ComponentName(app, RetouchService.class), 0).exported);
    }

    @Test public void batchIsDistinctAndSeparateFromReference() {
        ArrayList<Uri> batch = new ArrayList<>(Arrays.asList(image(2), image(3), image(4)));
        assertTrue(RetouchSelection.validBatch(batch, image(1)));
        assertFalse(RetouchSelection.validBatch(batch, image(2)));
        batch.remove(2);
        assertTrue(RetouchSelection.validBatch(batch, image(1)));
        batch.add(image(2));
        assertFalse(RetouchSelection.validBatch(batch, image(1)));
    }
    @Test public void queueAllowsOneThroughTen() {
        ArrayList<Uri> batch = new ArrayList<>();
        assertFalse(RetouchSelection.validBatch(batch, image(0)));
        for (int i = 1; i <= 10; i++) {
            batch.add(image(i));
            assertTrue(RetouchSelection.validBatch(batch, image(0)));
        }
        batch.add(image(11));
        assertFalse(RetouchSelection.validBatch(batch, image(0)));
    }

    @Test public void chooserShowsPreferredThenFrequentlyUsedAndGroupsApps() {
        android.content.SharedPreferences prefs = InstrumentationRegistry
                .getInstrumentation().getContext().getSharedPreferences("chooser-test", 0);
        prefs.edit().clear().commit();
        ArrayList<PhotoEditor> routes = new ArrayList<>();
        for (String name : Arrays.asList("A", "B", "C", "D")) {
            for (String action : PhotoEditor.ACTIONS) {
                routes.add(new PhotoEditor(new ComponentName(name, "Editor"), action, name));
            }
        }
        PhotoEditor preferred = routes.get(10), frequent = routes.get(5);
        frequent.recordLaunch(prefs);
        prefs.edit().putString("route", preferred.key()).apply();
        PhotoEditor.rank(routes, prefs);
        List<PhotoEditor> first = PhotoEditor.shortlist(routes);
        assertEquals(3, first.size());
        assertEquals(preferred, first.get(0));
        assertEquals(frequent, first.get(1));
        assertEquals(Intent.ACTION_EDIT, first.get(2).action);
        assertEquals(12, routes.size());
    }

    @Test public void onlySelectedPhotoGetsTemporaryReadAccess() {
        for (String action : PhotoEditor.ACTIONS) {
            Uri b = image(2);
            ComponentName chosen = new ComponentName("example.editor", "example.editor.Canvas");
            PhotoEditor editor = new PhotoEditor(chosen, action, "Editor");
            Intent send = editor.open(b, "image/jpeg");
            assertEquals(chosen, send.getComponent());
            Intent next = editor.open(image(3), "image/jpeg");
            assertEquals(chosen, next.getComponent());
            assertEquals(1, next.getClipData().getItemCount());
            assertEquals(image(3), next.getClipData().getItemAt(0).getUri());
            assertEquals(1, send.getClipData().getItemCount());
            assertEquals(b, send.getClipData().getItemAt(0).getUri());
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK, send.getFlags());
            assertEquals(b, Intent.ACTION_SEND.equals(action) ? send.getParcelableExtra(Intent.EXTRA_STREAM) : send.getData());
        }
    }
}
