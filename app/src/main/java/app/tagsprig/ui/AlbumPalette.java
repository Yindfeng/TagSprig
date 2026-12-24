package app.tagsprig.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.content.SharedPreferences;

public final class AlbumPalette {
    private AlbumPalette() {}

    public static final String DARK = "dark";

    public static Context appearance(Context base) {
        Configuration override = new Configuration();
        override.uiMode = preferences(base).getBoolean(DARK, false)
                ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        return base.createConfigurationContext(override);
    }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }
}
