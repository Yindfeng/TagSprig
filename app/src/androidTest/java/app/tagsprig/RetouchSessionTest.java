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
        for (String action : Xingtu.ACTIONS) {
            Uri b = image(2);
            Intent send = Xingtu.handoff(action, b, "image/jpeg");
            assertEquals(Xingtu.PACKAGE, send.getPackage());
            assertEquals(1, send.getClipData().getItemCount());
            assertEquals(b, send.getClipData().getItemAt(0).getUri());
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK, send.getFlags());
            assertEquals(b, Intent.ACTION_SEND.equals(action) ? send.getParcelableExtra(Intent.EXTRA_STREAM) : send.getData());
        }
    }
}
