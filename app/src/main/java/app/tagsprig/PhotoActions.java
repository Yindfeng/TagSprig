package app.tagsprig;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import app.tagsprig.GalleryLibrary.Photo;
import java.io.File;
import java.util.*;

final class PhotoActions {
    static Intent build(Context context, List<Photo> photos, boolean edit) {
        if (photos.isEmpty() || (edit && photos.size() != 1)) throw new IllegalArgumentException();
        ArrayList<Uri> items = new ArrayList<>();
        for (Photo p : photos) items.add(p.localId == null ? p.uri :
                FileProvider.getUriForFile(context, context.getPackageName() + ".photos",
                        new File(p.uri.getPath()), p.name));
        Uri first = items.get(0);
        ClipData clip = ClipData.newRawUri("照片", first);
        for (int i = 1; i < items.size(); i++) clip.addItem(new ClipData.Item(items.get(i)));
        Intent intent;
        if (edit) intent = new Intent(Intent.ACTION_EDIT).setDataAndType(first, "image/*");
        else if (items.size() == 1) intent = new Intent(Intent.ACTION_SEND).setType("image/*")
                .putExtra(Intent.EXTRA_STREAM, first);
        else intent = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, items);
        intent.setClipData(clip);
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static void open(Activity host, List<Photo> photos, boolean edit) {
        try {
            Intent intent = build(host, photos, edit);
            if (edit && intent.resolveActivity(host.getPackageManager()) == null) {
                Toast.makeText(host, "没有可用的编辑入口，请选择分享应用", Toast.LENGTH_SHORT).show();
                intent = build(host, photos, false);
            }
            host.startActivity(Intent.createChooser(intent, "选择应用"));
        } catch (RuntimeException ex) {
            Toast.makeText(host, "无法打开，请检查照片权限或减少分享张数", Toast.LENGTH_LONG).show();
        }
    }
}
