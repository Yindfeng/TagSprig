package app.tagsprig;

final class PhotoFeatures {
    final int colors;
    final boolean sweet;
    final boolean portrait;
    final String text;
    final boolean complete;
    final boolean monochrome;
    final byte[] embedding;
    private final float inverseLength;

    PhotoFeatures(int colors, boolean sweet, boolean portrait, String text, boolean complete) {
        this(colors, sweet, portrait, text, complete, false, null);
    }

    PhotoFeatures(int colors, boolean sweet, boolean portrait, String text, boolean complete, boolean monochrome, byte[] embedding) {
        this.colors = colors;
        this.sweet = sweet;
        this.portrait = portrait;
        this.text = text;
        this.complete = complete;
        this.monochrome = monochrome;
        this.embedding = embedding;
        int squared = 0;
        if (embedding != null) for (byte v : embedding) squared += v * v;
        inverseLength = squared == 0 ? 0 : (float)(1 / Math.sqrt(squared));
    }

    float similarity(float[] phrase) {
        if (embedding == null || phrase == null || phrase.length != embedding.length) return -1;
        float dot = 0;
        for (int i = 0; i < embedding.length; i++) dot += embedding[i] * phrase[i];
        return dot * inverseLength;
    }
}
