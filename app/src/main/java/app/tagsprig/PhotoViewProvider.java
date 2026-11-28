package app.tagsprig;

import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import androidx.core.content.FileProvider;
import java.io.IOException;

/** Local originals have opaque filenames; report the image type to the phone's viewer. */
public final class PhotoViewProvider extends FileProvider {
    @Override public String getType(Uri uri) {
        BitmapFactory.Options header = new BitmapFactory.Options();
        header.inJustDecodeBounds = true;
        try (ParcelFileDescriptor fd = openFile(uri, "r")) {
            BitmapFactory.decodeFileDescriptor(fd.getFileDescriptor(), null, header);
        } catch (IOException ignored) { }
        return header.outMimeType == null ? "image/*" : header.outMimeType;
    }
}
