package app.tagsprig;

import android.content.ContentResolver;
import android.database.Cursor;
import androidx.exifinterface.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;

final class RetakeTime {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", Locale.ROOT);
    private static final DateTimeFormatter EXIF = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    static String format(long timestamp) {
        return timestamp <= 0 ? "拍摄时间未知" :
                DISPLAY.format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()));
    }

    static String read(ContentResolver resolver, Uri uri) {
        // Preserve the local wall clock recorded by the original camera, including on a trip.
        try (InputStream in = resolver.openInputStream(uri)) {
            if (in != null) {
                String value = new ExifInterface(in).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
                if (value != null) return DISPLAY.format(LocalDateTime.parse(value, EXIF));
            }
        } catch (IOException | RuntimeException ignored) { /* Some pickers strip EXIF. */ }
        String column = MediaStore.Images.Media.DATE_TAKEN;
        try (Cursor c = resolver.query(uri, new String[]{column}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getColumnIndex(column) >= 0)
                return format(c.getLong(c.getColumnIndexOrThrow(column)));
        } catch (RuntimeException ignored) { /* No capture date available from this provider. */ }
        return format(0);
    }
}
