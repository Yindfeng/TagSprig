package app.tagsprig.media;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoUrisTest {
    @Test public void selectionKeepsPickerOrderAndSkipsDuplicatesAndFilePaths() {
        Uri b = Uri.parse("content://media/external/images/media/2");
        Uri c = Uri.parse("content://media/external/images/media/3");
        ClipData clip = ClipData.newRawUri("B", b);
        clip.addItem(new ClipData.Item(Uri.parse("file:///private.jpg")));
        clip.addItem(new ClipData.Item(c));
        Intent result = new Intent().setData(b);
        result.setClipData(clip);
        assertEquals(Arrays.asList(b, c), PhotoUris.selection(result));
        assertTrue(PhotoUris.selection(null).isEmpty());
    }
}
