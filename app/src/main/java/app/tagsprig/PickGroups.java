package app.tagsprig;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.Uri;
import app.tagsprig.GalleryLibrary.Photo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Temporary, bounded thumbnail comparisons for the open picking session only. */
final class PickGroups {
    static final int LIMIT = 200;
    final List<Photo> photos = new ArrayList<>();
    final boolean singles;
    private final Signature anchor;

    private PickGroups(Signature first) {
        anchor = first;
        singles = first == null;
    }

    // Input is newest first. A gap over 30 minutes starts a new session.
    static List<PickGroups> sessions(List<Photo> batch) {
        if (batch.size() > LIMIT) throw new IllegalArgumentException("Batch exceeds picking limit");
        List<PickGroups> groups = new ArrayList<>();
        long previous = 0;
        PickGroups group = null;
        for (Photo photo : batch) {
            if (group == null || previous - photo.time > 30 * 60_000L || (photo.time <= 0 && previous > 0)) {
                group = new PickGroups(null);
                groups.add(group);
            }
            group.photos.add(photo);
            previous = photo.time;
        }
        return groups;
    }

    static Bitmap decode(Context context, Uri uri, int longEdge) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri),
                (decoder, info, source) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    float scale = Math.min(1f, longEdge / (float) Math.max(w, h));
                    decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
    }

    static List<PickGroups> build(Context context, List<Photo> batch, IntConsumer progress)
            throws InterruptedException {
        if (batch.size() > LIMIT) throw new IllegalArgumentException("Batch exceeds picking limit");
        List<PickGroups> groups = new ArrayList<>();
        for (Photo photo : batch) {
            if (Thread.interrupted()) throw new InterruptedException();
            Signature sig = null;
            try {
                Bitmap sample = decode(context, photo.uri, 144);
                try { sig = new Signature(sample); }
                finally { sample.recycle(); }
            } catch (IOException | RuntimeException unavailable) {
                // Leave unreadable entries out of similarity matches, never out of the review.
            }
            PickGroups match = null;
            double closest = 1;
            if (sig != null) {
                for (PickGroups group : groups) {
                    if (group.singles) continue;
                    Photo first = group.photos.get(0);
                    long gap = Math.abs(first.time - photo.time);
                    boolean burst = first.time > 0 && photo.time > 0 && gap < 90_000;
                    double distance = group.anchor.distance(sig);
                    // Compare to the first frame, not just the previous one, to avoid chaining scenes.
                    if (distance < closest && distance < (burst ? .19 : .108)) {
                        match = group;
                        closest = distance;
                    }
                }
            }
            if (match == null) {
                match = new PickGroups(sig);
                groups.add(match);
            }
            match.photos.add(photo);
            progress.accept(1);
        }
        PickGroups single = new PickGroups(null);
        groups.removeIf(group -> {
            if (group.photos.size() != 1) return false;
            single.photos.add(group.photos.get(0));
            return true;
        });
        if (!single.photos.isEmpty()) groups.add(single);
        return groups;
    }

    static final class Signature {
        private static final int SIDE = 12;
        private final int[] luma = new int[SIDE * SIDE];
        private final float aspect;
        private float mean, red, blue;
        private long edges;

        Signature(Bitmap source) {
            aspect = source.getWidth() / (float) source.getHeight();
            Bitmap small = Bitmap.createScaledBitmap(source, SIDE, SIDE, true);
            small.getPixels(luma, 0, SIDE, 0, 0, SIDE, SIDE);
            if (small != source) small.recycle();
            for (int i = 0; i < luma.length; i++) {
                int c = luma[i];
                luma[i] = (77 * Color.red(c) + 150 * Color.green(c) + 29 * Color.blue(c)) >> 8;
                mean += luma[i];
                red += Color.red(c) - luma[i];
                blue += Color.blue(c) - luma[i];
            }
            mean /= luma.length;
            red /= luma.length;
            blue /= luma.length;
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int i = (y * 11 / 7) * SIDE + x * 10 / 7;
                    edges = (edges << 1) | (luma[i] > luma[i + 1] + 3 ? 1 : 0);
                }
            }
        }

        double distance(Signature other) {
            if (Math.abs(Math.log(aspect / other.aspect)) > .25) return 1;
            double structure = 0;
            for (int i = 0; i < luma.length; i++)
                structure += Math.abs((luma[i] - mean) - (other.luma[i] - other.mean));
            double color = Math.abs(red - other.red) + Math.abs(blue - other.blue);
            return structure / (255 * luma.length) + .19 * Long.bitCount(edges ^ other.edges) / 64
                    + color / 480 + Math.abs(mean - other.mean) / 1000;
        }
    }
}
