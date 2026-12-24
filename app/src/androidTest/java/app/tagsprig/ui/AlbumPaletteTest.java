package app.tagsprig.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class AlbumPaletteTest {
    @Test public void savedChoiceMatchesButtonsAndSystemWidgets() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences prefs = AlbumPalette.preferences(context);
        String previous = prefs.getString(AlbumPalette.KEY, null);
        try {
            prefs.edit().putString(AlbumPalette.KEY, "unknown").apply();
            assertEquals(AlbumPalette.BLUE_GRAY, AlbumPalette.current(context));
            prefs.edit().putString(AlbumPalette.KEY, "IRIS").apply();
            assertEquals(AlbumPalette.BLUE_GRAY, AlbumPalette.current(context));
            for (AlbumPalette palette : AlbumPalette.values()) {
                palette.save(context);
                assertEquals(palette, AlbumPalette.current(context));
                AlbumUi ui = new AlbumUi(context);
                assertEquals(context.getColor(palette.tint), ui.pale);
                ContextThemeWrapper themed = new ContextThemeWrapper(context, palette.theme);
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
            prefs.edit().putString(AlbumPalette.KEY, previous).apply();
        }
    }
}
