package app.tagsprig.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import app.tagsprig.R;

public enum AlbumPalette {
    BLUE_GRAY("灰蓝", R.color.blue_gray, R.color.tint, R.style.TagSprigTheme),
    OCEAN("海蓝", R.color.ocean, R.color.ocean_tint, R.style.ThemeOcean),
    PINE("松绿", R.color.pine, R.color.pine_tint, R.style.ThemePine),
    ROSE("玫瑰红", R.color.rose, R.color.rose_tint, R.style.ThemeRose),
    AMBER("琥珀棕", R.color.amber, R.color.amber_tint, R.style.ThemeAmber);

    public static final String DARK = "dark";

    public static Context appearance(Context base) {
        Configuration override = new Configuration();
        override.uiMode = preferences(base).getBoolean(DARK, false)
                ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        return base.createConfigurationContext(override);
    }

    public static final String KEY = "palette";
    public final String label;
    public final int accent, tint, theme;

    AlbumPalette(String label, int accent, int tint, int theme) {
        this.label = label;
        this.accent = accent;
        this.tint = tint;
        this.theme = theme;
    }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }

    public static AlbumPalette current(Context context) {
        String saved = preferences(context).getString(KEY, BLUE_GRAY.name());
        for (AlbumPalette palette : values()) if (palette.name().equals(saved)) return palette;
        return BLUE_GRAY;
    }

    public void save(Context context) {
        preferences(context).edit().putString(KEY, name()).apply();
    }
}
