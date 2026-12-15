package app.tagsprig;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;

/** A date is a local calendar day, independent of the image's EXIF time and timezone. */
final class CalendarPhotos {
    private final Context context;
    private final File directory;

    CalendarPhotos(Context context) {
        this(context, new File(context.getFilesDir(), "calendar"));
    }

    CalendarPhotos(Context context, File directory) {
        this.context = context.getApplicationContext();
        this.directory = directory;
    }

    private File file(LocalDate day) {
        return new File(directory, day + ".jpg");
    }

    boolean contains(LocalDate day) {
        return file(day).isFile();
    }

    // Match month and day exactly, including Feb 29. Never inspect MediaStore here.
    List<LocalDate> anniversaries(LocalDate day) {
        List<LocalDate> result = new ArrayList<>();
        MonthDay date = MonthDay.from(day);
        for (int year = day.getYear() - 1; year >= 1900; year--) {
            if (!date.isValidYear(year)) continue;
            LocalDate prior = date.atYear(year);
            if (contains(prior)) result.add(prior);
        }
        return result;
    }

    // All reads and writes are serialized on the calendar worker. A failed replacement
    // must leave the previous day's image intact, even when storage runs out.
    void put(LocalDate day, Uri source) throws IOException {
        Bitmap image = RetouchImages.preview(context, source, 1440);
        AtomicFile destination = new AtomicFile(file(day));
        FileOutputStream stream = destination.startWrite();
        try {
            if (!image.compress(Bitmap.CompressFormat.JPEG, 90, stream)) {
                throw new IOException("Calendar image encoding failed");
            }
            stream.getFD().sync();
            destination.finishWrite(stream);
        } catch (IOException | RuntimeException ex) {
            destination.failWrite(stream);
            throw ex;
        } finally {
            image.recycle();
        }
    }

    Bitmap read(LocalDate day, int edge) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(day)), (decoder, info, src) -> {
            int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            decoder.setTargetSampleSize(Math.max(1, longest / edge));
        });
    }

    void remove(LocalDate day) throws IOException {
        AtomicFile image = new AtomicFile(file(day));
        image.delete();
        if (contains(day)) throw new IOException("Calendar image still exists");
    }
}
