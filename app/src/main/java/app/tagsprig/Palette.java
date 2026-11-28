package app.tagsprig;

/** Histogram over a uniformly downsampled full image, including its neutral tones. */
final class Palette {
    private static final String NAMES = "红橙黄绿青蓝紫粉棕黑白灰";
    int colors;
    boolean monochrome;
    double pastel, pink, bright, softWarm;

    static int mask(String term) {
        char hue = term.startsWith("粉红") ? '粉' : term.charAt(0);
        return 1 << NAMES.indexOf(hue == '橘' ? '橙' : hue);
    }

    static Palette measure(int[] pixels) {
        Palette palette = new Palette();
        int[] bins = new int[NAMES.length()];
        int count = 0;
        int neutral = 0;
        float low = 1, high = 0;
        for (int pixel : pixels) {
            if ((pixel >>> 24) < 128) continue;
            float r = (pixel >> 16 & 255) / 255f, g = (pixel >> 8 & 255) / 255f, b = (pixel & 255) / 255f;
            float value = Math.max(Math.max(r, g), b);
            float delta = value - Math.min(Math.min(r, g), b);
            float saturation = value == 0 ? 0 : delta / value;
            if (delta < .045f) neutral++;
            low = Math.min(low, value);
            high = Math.max(high, value);
            float hue = 0;
            if (delta > 0) {
                if (value == r) hue = (g - b) / delta;
                else if (value == g) hue = 2 + (b - r) / delta;
                else hue = 4 + (r - g) / delta;
                hue = (hue * 60 + 360) % 360;
            }
            char color;
            if (value < .18) color = '黑';
            else if (saturation < .09) color = value > .86 ? '白' : '灰';
            else if (hue >= 315 && hue < 355 && value > .48 && saturation < .65) color = '粉';
            else if ((hue >= 310 || hue < 12) && value > .72 && (saturation < .60 || hue < 350 && hue >= 310)) color = '粉';
            else if (hue < 15 || hue >= 345) color = '红';
            else if (hue < 48 && value < .69) color = '棕';
            else if (hue < 43) color = '橙';
            else if (hue < 70) color = '黄';
            else if (hue < 165) color = '绿';
            else if (hue < 196) color = '青';
            else if (hue < 258) color = '蓝';
            else color = '紫';
            bins[NAMES.indexOf(color)]++;
            count++;
            if (value > .72) palette.bright++;
            if (value > .75 && saturation > .09 && saturation < .46) palette.pastel++;
            if (hue >= 10 && hue <= 64 && value >= .65 && saturation >= .10 && saturation <= .55) palette.softWarm++;
            if (color == '粉') palette.pink++;
        }
        if (count > 0) {
            palette.monochrome = neutral >= .96 * count && high - low >= .15f;
            for (int i = 0; i < bins.length; i++) if (bins[i] >= count * .16) palette.colors |= 1 << i;
            palette.pastel /= count;
            palette.pink /= count;
            palette.bright /= count;
            palette.softWarm /= count;
        }
        return palette;
    }
}
