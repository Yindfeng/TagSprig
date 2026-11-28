package app.tagsprig;

import android.content.Context;
import android.content.SharedPreferences;

enum AlbumPalette {
    IRIS("鸢尾紫", R.color.iris, R.color.tint, R.style.TagSprigTheme),
    OCEAN("海蓝", R.color.ocean, R.color.ocean_tint, R.style.ThemeOcean),
    PINE("松绿", R.color.pine, R.color.pine_tint, R.style.ThemePine),
    ROSE("玫瑰红", R.color.rose, R.color.rose_tint, R.style.ThemeRose),
    AMBER("琥珀棕", R.color.amber, R.color.amber_tint, R.style.ThemeAmber);

    static final String KEY = "palette";
    final String label;
    final int accent, tint, theme;

    AlbumPalette(String label, int accent, int tint, int theme) {
        this.label = label;
        this.accent = accent;
        this.tint = tint;
        this.theme = theme;
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }

    static AlbumPalette current(Context context) {
        String saved = preferences(context).getString(KEY, IRIS.name());
        for (AlbumPalette palette : values()) if (palette.name().equals(saved)) return palette;
        return IRIS;
    }

    void save(Context context) {
        preferences(context).edit().putString(KEY, name()).apply();
    }
}
