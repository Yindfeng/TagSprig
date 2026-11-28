package app.tagsprig;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;

final class RetouchImages {
    static ArrayList<Uri> selection(Intent data) {
        LinkedHashSet<Uri> unique = new LinkedHashSet<>();
        if (data != null) {
            if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++)
                unique.add(data.getClipData().getItemAt(i).getUri());
            unique.add(data.getData());
        }
        unique.removeIf(uri -> uri == null || !"content".equals(uri.getScheme()));
        return new ArrayList<>(unique);
    }

    static boolean validBatch(ArrayList<Uri> items, Uri reference) {
        return reference != null && items != null && items.size() >= 3 && items.size() <= 5
                && !items.contains(reference) && !items.contains(null) && new LinkedHashSet<>(items).size() == items.size();
    }

    static Bitmap preview(Context context, Uri uri, int edge) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri), (decoder, info, source) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float scale = Math.min(1f, edge / (float) Math.max(w, h));
            decoder.setTargetSize(Math.max(1, Math.round(scale * w)), Math.max(1, Math.round(scale * h)));
        });
    }

    static String name(ContentResolver resolver, Uri uri, String fallback) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) { }
        return fallback;
    }
}
