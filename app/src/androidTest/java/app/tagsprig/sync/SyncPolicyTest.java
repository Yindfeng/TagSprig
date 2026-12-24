package app.tagsprig.sync;

import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public class SyncPolicyTest {
    @Test public void localizedInputStillRequiresPrivateIPv4() throws Exception {
        String input = PhoneLink.normalize(" 192。 168．1.20 ");
        assertEquals("192.168.1.20",PhoneLink.address(input).getHostAddress());
        try { PhoneLink.address(PhoneLink.normalize("198。51。100。7")); fail(); }
        catch (IOException expected) { }
    }

    @Test public void sampleIdentifiesAnAppDirectoryAndVolumeWithoutFilenameRules() {
        String path = "Pictures/Summer 午后/", first = "test.editor.a", second = "test.editor.b";
        PhotoSource source = PhotoSource.from(new PhotoSource("external_primary",first,path).key);
        assertTrue(source.matches(first,path,"image/jpeg",11,10));
        assertTrue(source.matches(first,path,"image/png",11,10));
        assertFalse(source.matches(null,path,"image/jpeg",11,10));
        assertFalse(source.matches(second,path,"image/jpeg",11,10));
        assertFalse(source.matches(first,path,"image/jpeg",10,10));
        assertFalse(source.matches(first,"Pictures/","image/jpeg",11,10));
        assertFalse(source.matches(first,path,"video/mp4",11,10));
        assertTrue(new PhotoSource("external_primary",second,path).matches(second,path,"image/webp",12,10));
        assertNotEquals(source.key,new PhotoSource("sdcard",first,path).key);
    }

    @Test public void requiresPrivateIPv4() throws Exception {
        assertEquals("192.168.1.1",PhoneLink.address("192.168.1.1").getHostAddress());
        for (String host : new String[]{"localhost","127.0.0.1","198.51.100.1","172.32.0.2","::1"}) {
            try { PhoneLink.address(host); fail("Unexpected destination"); }
            catch (IOException expected) { }
        }
    }

    @Test public void requiresLocalSubdirectory() {
        String authority = "com.android.externalstorage.documents";
        assertEquals("Pictures/Edits",ExportSync.folder(
                DocumentsContract.buildTreeDocumentUri(authority,"primary:Pictures/Edits")));
        for (Uri tree : new Uri[]{DocumentsContract.buildTreeDocumentUri(authority,"primary:"),
                DocumentsContract.buildTreeDocumentUri("example.cloud","primary:Pictures")}) {
            try { ExportSync.folder(tree); fail("Unexpected source"); }
            catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void noUploadWithoutConfirmedComputer() {
        try (PhoneLink link = new PhoneLink()) {
            link.send(new byte[32],new ByteArrayInputStream(new byte[24]),24,new byte[32],() -> true);
            fail("Unexpected send");
        } catch (IOException expected) { }
    }
}
