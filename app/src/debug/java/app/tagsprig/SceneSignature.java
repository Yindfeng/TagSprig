package app.tagsprig;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import java.util.ArrayList;
import java.util.List;

/** Compares structure in the portrait crop and distinctive local details across small changes of viewpoint. */
final class SceneSignature {
    private static final int W = 96, H = 128;
    private final float[] layout = new float[12 * 16];
    private final float[] edges = new float[2 * layout.length];
    private final List<Patch> patches = new ArrayList<>();

    SceneSignature(Bitmap source) {
        int w = source.getWidth(), h = source.getHeight();
        int cw = Math.max(1, Math.min(w, h * 3 / 4)), ch = Math.max(1, Math.min(h, w * 4 / 3));
        int x0 = (w - cw) / 2, y0 = (h - ch) / 2;
        Bitmap small = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Bitmap input = source.getConfig() == Bitmap.Config.HARDWARE
                ? source.copy(Bitmap.Config.ARGB_8888, false) : source;
        new Canvas(small).drawBitmap(input, new Rect(x0, y0, x0 + cw, y0 + ch),
                new Rect(0, 0, W, H), new Paint(Paint.FILTER_BITMAP_FLAG));
        if (input != source) input.recycle();
        int[] gray = new int[W * H];
        small.getPixels(gray, 0, W, 0, 0, W, H);
        small.recycle();
        for (int i = 0; i < gray.length; i++) {
            int p = gray[i];
            gray[i] = (77 * (p >> 16 & 255) + 150 * (p >> 8 & 255) + 29 * (p & 255)) >> 8;
            layout[i / W / 8 * 12 + i % W / 8] += gray[i] / 64f;
        }
        for (int i = 0; i < layout.length; i++) {
            if (i % 12 > 0) edges[2 * i] = layout[i] - layout[i - 1];
            if (i >= 12) edges[2 * i + 1] = layout[i] - layout[i - 12];
        }
        normalize(layout, true);
        normalize(edges, false);
        for (int y = 0; y < H; y += 16)
            for (int x = 0; x < W; x += 16) addCorner(gray, x, y);
    }

    // Pick at most one point per cell. A strong edge in just one direction is ambiguous.
    private void addCorner(int[] gray, int left, int top) {
        double best = 1800;
        int at = -1;
        for (int y = Math.max(8, top); y < Math.min(H - 8, top + 16); y++) {
            for (int x = Math.max(8, left); x < Math.min(W - 8, left + 16); x++) {
                int xx = 0, yy = 0, xy = 0;
                for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
                    int p = (y + j) * W + x + i;
                    int dx = gray[p + 1] - gray[p - 1], dy = gray[p + W] - gray[p - W];
                    xx += dx * dx;
                    yy += dy * dy;
                    xy += dx * dy;
                }
                double strength = ((double) xx * yy - (double) xy * xy) / (xx + yy + 1);
                if (strength > best) { best = strength; at = y * W + x; }
            }
        }
        if (at < 0) return;
        float[] values = new float[64];
        for (int i = 0; i < 64; i++) {
            int p = at + (i / 8 * 2 - 8) * W + i % 8 * 2 - 8;
            values[i] = (gray[p] + gray[p + 1] + gray[p + W] + gray[p + W + 1]) / 4f;
        }
        if (normalize(values, true)) patches.add(new Patch(at % W, at / W, values));
    }

    private static boolean normalize(float[] v, boolean center) {
        float mean = 0;
        if (center) for (float x : v) mean += x / v.length;
        float sum = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] -= mean;
            sum += v[i] * v[i];
        }
        if (sum < v.length * 16) {
            java.util.Arrays.fill(v, 0);
            return false;
        }
        float scale = (float) (1 / Math.sqrt(sum));
        for (int i = 0; i < v.length; i++) v[i] *= scale;
        return true;
    }

    private static float dot(float[] a, float[] b) {
        float score = 0;
        for (int i = 0; i < a.length; i++) score += a[i] * b[i];
        return score;
    }

    private static final class Patch {
        final int x, y;
        final float[] values;
        Patch(int x, int y, float[] values) { this.x = x; this.y = y; this.values = values; }
    }

    // Discard weak matches and repeating details. Count distinct pairs that agree on displacement.
    double similarity(SceneSignature other) {
        double aligned = .55 * dot(layout, other.layout) + .45 * dot(edges, other.edges);
        int n = other.patches.size();
        int[] dx = new int[n], dy = new int[n];
        float[] quality = new float[n];
        for (Patch a : patches) {
            int target = -1;
            float first = 0, second = 0;
            for (int i = 0; i < n; i++) {
                float score = dot(a.values, other.patches.get(i).values);
                if (score > first) { second = first; first = score; target = i; }
                else if (score > second) second = score;
            }
            if (first < .82f || first - second < .045f || first <= quality[target]) continue;
            Patch b = other.patches.get(target);
            dx[target] = b.x - a.x;
            dy[target] = b.y - a.y;
            quality[target] = first;
        }
        int support = 0;
        for (int i = 0; i < n; i++) if (quality[i] > 0) {
            int votes = 0;
            for (int j = 0; j < n; j++) {
                if (quality[j] > 0 && Math.abs(dx[i] - dx[j]) <= 6 && Math.abs(dy[i] - dy[j]) <= 6) votes++;
            }
            support = Math.max(support, votes);
        }
        if (support < 5 && (aligned < .78 || n < 3 || patches.size() < 3)) return 0;
        return Math.max(aligned, .68 + .02 * Math.min(support, 15));
    }
}
