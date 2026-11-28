package app.tagsprig;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class RetouchSessionTest {
    private Uri image(int id) { return Uri.parse("content://media/external/images/media/" + id); }
    @Test public void batchIsDistinctAndSeparateFromReference() {
        ArrayList<Uri> batch = new ArrayList<>(Arrays.asList(image(2), image(3), image(4)));
        assertTrue(RetouchImages.validBatch(batch, image(1)));
        assertFalse(RetouchImages.validBatch(batch, image(2)));
        batch.remove(2);
        assertFalse(RetouchImages.validBatch(batch, image(1)));
        batch.add(image(2));
        assertFalse(RetouchImages.validBatch(batch, image(1)));
        ClipData clip = ClipData.newRawUri("B", image(2));
        clip.addItem(new ClipData.Item(image(3)));
        Intent result = new Intent().setData(image(2));
        result.setClipData(clip);
        assertEquals(Arrays.asList(image(2), image(3)), RetouchImages.selection(result));
    }
    @Test public void onlySelectedPhotoGetsTemporaryReadAccess() {
        for (String action : PhotoEditor.ACTIONS) {
            Uri b = image(2);
            android.content.ComponentName chosen = new android.content.ComponentName("example.editor", "example.editor.Canvas");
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
