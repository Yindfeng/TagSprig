package app.tagsprig.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.TypedValue;
import app.tagsprig.R;
import android.view.ContextThemeWrapper;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class AlbumPaletteTest {
    @Test public void bothModesIgnoreLegacyPaletteAndMatchSystemWidgets() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences prefs = AlbumPalette.preferences(context);
        String previous = prefs.getString("palette", null);
        boolean hadDark = prefs.contains(AlbumPalette.DARK);
        boolean dark = prefs.getBoolean(AlbumPalette.DARK, false);
        try {
            for (boolean night : new boolean[]{false,true}) {
                prefs.edit().putString("palette", night ? "IRIS" : "ROSE")
                        .putBoolean(AlbumPalette.DARK,night).apply();
                Context mode = AlbumPalette.appearance(context);
                AlbumUi ui = new AlbumUi(mode);
                assertEquals(night ? 0xff1b1816 : 0xfffaf8f4, ui.paper);
                assertEquals(night ? 0xffa6c6e1 : 0xff40658a, ui.accent);
                assertEquals(mode.getColor(R.color.tint), ui.pale);
                assertFalse(ui.scroll().isVerticalScrollBarEnabled());
                assertNotNull(mode.getDrawable(R.drawable.paper));
                ContextThemeWrapper themed = new ContextThemeWrapper(mode, R.style.TagSprigTheme);
                TypedValue accent = new TypedValue();
                assertTrue(themed.getTheme().resolveAttribute(android.R.attr.colorAccent, accent, true));
                assertEquals(ui.accent, accent.data);
                TypedValue dialog = new TypedValue();
                assertTrue(themed.getTheme().resolveAttribute(android.R.attr.alertDialogTheme, dialog, true));
                ContextThemeWrapper popup = new ContextThemeWrapper(themed, dialog.resourceId);
                assertTrue(popup.getTheme().resolveAttribute(android.R.attr.colorAccent, accent, true));
                assertEquals(ui.accent, accent.data);
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit().putString("palette", previous);
            if (hadDark) restore.putBoolean(AlbumPalette.DARK,dark);
            else restore.remove(AlbumPalette.DARK);
            restore.apply();
        }
    }
}
