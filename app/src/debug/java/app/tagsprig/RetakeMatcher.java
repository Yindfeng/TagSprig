package app.tagsprig;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.MediaStore;
import android.util.Size;

import java.io.IOException;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.Set;

import static android.provider.MediaStore.Images.Media.*;

/** A single, bounded lookup after capture. No gallery index or persistent features. */
final class RetakeMatcher {
    static final int LIMIT = 48;
    private final ContentResolver resolver;
    private final CancellationSignal cancel;
    private final Set<Uri> candidates = new LinkedHashSet<>();
    private final ZoneId zone = ZoneId.systemDefault();

    RetakeMatcher(ContentResolver resolver, CancellationSignal cancel) {
        this.resolver = resolver;
        this.cancel = cancel;
    }

    Uri find(Uri saved, long shutterTime) throws IOException {
        LocalDate today = java.time.Instant.ofEpochMilli(shutterTime).atZone(zone).toLocalDate();
        collect(today, ContentUris.parseId(saved));
        if (candidates.isEmpty()) return null;
        SceneSignature current = signature(saved);
        double best = 0;
        Uri choice = null;
        for (Uri uri : candidates) {
            cancel.throwIfCanceled();
            try {
                double score = current.similarity(signature(uri));
                // Iteration order breaks ties in favor of the anniversary, never overrides a weak visual match.
                if (score > best) {
                    choice = uri;
                    best = score;
                }
            } catch (OperationCanceledException stopped) {
                throw stopped;
            } catch (IOException | RuntimeException unavailable) {
                // One inaccessible thumbnail must not block the remaining candidates.
            }
        }
        return choice;
    }

    private SceneSignature signature(Uri uri) throws IOException {
        Bitmap thumb = resolver.loadThumbnail(uri, new Size(192, 192), cancel);
        try { return new SceneSignature(thumb); }
        finally { thumb.recycle(); }
    }

    private long midnight(LocalDate date) {
        return date.atStartOfDay(zone).toInstant().toEpochMilli();
    }

    private void collect(LocalDate today, long exclude) {
        // Reserve room for other dates even when a single anniversary has a burst of shots.
        for (int years = 1; years <= 6; years++) {
            if (today.getMonthValue() == 2 && today.getDayOfMonth() == 29 && !Year.isLeap(today.getYear() - years)) continue;
            LocalDate day = today.minusYears(years);
            range(day, day.plusDays(1), 4, exclude);
        }
        // Sample both sides of last year's visit, including a return on a slightly different day.
        LocalDate lastYear = today.minusYears(1);
        range(lastYear.minusDays(30), lastYear, 6, exclude);
        range(lastYear.plusDays(1), lastYear.plusDays(31), 6, exclude, ContentResolver.QUERY_SORT_DIRECTION_ASCENDING);
        range(LocalDate.of(1970, 1, 1), today.withDayOfYear(1), LIMIT - candidates.size() - 6, exclude);
        range(today.withDayOfYear(1), today, LIMIT - candidates.size(), exclude);
    }

    private void range(LocalDate start, LocalDate end, int limit, long exclude) {
        range(start, end, limit, exclude, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
    }

    private void range(LocalDate start, LocalDate end, int limit, long exclude, int direction) {
        if (!start.isBefore(end) || limit <= 0) return;
        cancel.throwIfCanceled();
        Bundle args = new Bundle();
        args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
                DATE_TAKEN + " >= ? AND " + DATE_TAKEN + " < ? AND " + _ID + " != ?");
        args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                new String[]{String.valueOf(midnight(start)), String.valueOf(midnight(end)), String.valueOf(exclude)});
        args.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[]{DATE_TAKEN, _ID});
        args.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, direction);
        args.putInt(ContentResolver.QUERY_ARG_LIMIT, limit);
        args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE);
        args.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE);
        try (Cursor c = resolver.query(EXTERNAL_CONTENT_URI, new String[]{_ID, DATE_TAKEN, VOLUME_NAME}, args, cancel)) {
            if (c == null) return;
            while (limit-- > 0 && candidates.size() < LIMIT && c.moveToNext()) {
                if (c.getLong(0) == exclude) continue;
                candidates.add(ContentUris.withAppendedId(getContentUri(c.getString(2)), c.getLong(0)));
            }
        }
    }
}
