package app.tagsprig.retouch;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.util.ArrayList;
import app.tagsprig.media.PhotoUris;

/** A separate transient task returns the user to the editor that was underneath the overlay. */
public class ReferencePickerActivity extends Activity {
    static void open(Context context) {
        context.startActivity(new Intent(context, ReferencePickerActivity.class)
                .putExtra("session", RetouchService.sessionId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!sameSession()) { finish(); return; }
        if (state != null) return;
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 1);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "设备上没有图片选择器", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private boolean sameSession() {
        return RetouchService.active && RetouchService.sessionId.equals(getIntent().getStringExtra("session"));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && result == RESULT_OK && sameSession()) {
            ArrayList<Uri> selected = PhotoUris.selection(data);
            if (selected.size() == 1) {
                Uri next = selected.get(0);
                Intent change = new Intent(this, RetouchService.class).setAction(RetouchService.REPLACE_REFERENCE)
                        .setData(next).putExtra("session", getIntent().getStringExtra("session"));
                change.setClipData(ClipData.newRawUri("reference", next));
                change.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION |
                        (data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION));
                startService(change);
            }
        }
        finish();
    }
}
