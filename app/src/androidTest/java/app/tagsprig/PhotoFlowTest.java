package app.tagsprig;

import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.sync.SyncActivity;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoFlowTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private Photo sample(int id, long time, String name) {
        Photo photo = new Photo();
        photo.uri = Uri.parse("content://media/external/images/media/" + id);
        photo.identity = photo.uri.toString();
        photo.name = name;
        photo.time = time;
        photo.width = 1280;
        photo.height = 720;
        photo.bytes = 1024*1024;
        return photo;
    }

    @Test public void componentsPrivateAndNoEditorGate() throws Exception {
        android.content.pm.PackageManager pm = app.getPackageManager();
        String[] permissions = pm.getPackageInfo(app.getPackageName(),
                android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;
        assertFalse(Arrays.asList(permissions).contains(android.Manifest.permission.SYSTEM_ALERT_WINDOW));
        try {
            pm.getServiceInfo(new ComponentName(app,"app.tagsprig.retouch.RetouchService"),0);
            fail("Old overlay service is still accessible");
        } catch (android.content.pm.PackageManager.NameNotFoundException expected) { }
        assertFalse(pm.getActivityInfo(new ComponentName(app,SyncActivity.class),0).exported);
        try {
            pm.getActivityInfo(new ComponentName(app,"app.tagsprig.retouch.RetouchActivity"),0);
            fail("Old queue is still accessible");
        } catch (android.content.pm.PackageManager.NameNotFoundException expected) { }
    }

    @Test public void singleAndBatchShareAreReadOnly() {
        Photo a = sample(1,10,"a.jpg"), b = sample(2,5,"b.jpg");
        Intent single = PhotoActions.build(app,Collections.singletonList(a));
        assertEquals(Intent.ACTION_SEND,single.getAction());
        assertEquals(a.uri,single.getClipData().getItemAt(0).getUri());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,single.getFlags());
        assertEquals(1,single.getClipData().getItemCount());
        Intent send = PhotoActions.build(app,Arrays.asList(a,b));
        assertEquals(Intent.ACTION_SEND_MULTIPLE,send.getAction());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,send.getFlags());
        assertEquals(2,send.getClipData().getItemCount());
        assertEquals(b.uri,send.getClipData().getItemAt(1).getUri());
    }

    @Test public void combinedFilterAndSessionBoundary() {
        long now = System.currentTimeMillis();
        Photo a = sample(1,now,"a.JPG"), b = sample(2,now-1800000,"b.png"),
                c = sample(3,now-3600001,"c.jpeg");
        c.height = 2400;
        List<Photo> photos = Arrays.asList(a,b,c);
        Bundle spec = new Bundle();
        spec.putString("格式","JPEG");
        spec.putString("画幅","横向");
        spec.putString("大小","1 至 5 MB");
        spec.putString("时间","近 7 天");
        assertEquals(Collections.singletonList(a),new PhotoFilter(app,spec).apply(photos));
        assertEquals(2,PickGroups.sessions(photos).size());
        assertEquals(Arrays.asList(a,b),PickGroups.sessions(photos).get(0).photos);
    }
}
