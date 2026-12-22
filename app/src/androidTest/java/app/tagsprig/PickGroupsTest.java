package app.tagsprig;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.ui.AlbumPalette;
import app.tagsprig.ui.AlbumUi;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PickGroupsTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private Photo sample(int color, int height) throws Exception {
        File file = File.createTempFile("pick", ".png", context.getCacheDir());
        Bitmap bitmap = Bitmap.createBitmap(160, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try (FileOutputStream output = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally { bitmap.recycle(); }
        Photo p = new Photo();
        p.uri = Uri.fromFile(file);
        p.time = 123456789L;
        return p;
    }

    @Test public void sameSceneTogetherButDifferentColorsAndUnreadablePhotosRemainAvailable() throws Exception {
        Photo first = sample(Color.BLUE, 100);
        Photo second = sample(Color.rgb(4, 4, 250), 100);
        Photo red = sample(Color.RED, 100);
        Photo portrait = sample(Color.BLUE, 260);
        Photo missing = sample(Color.BLACK, 100);
        List<Photo> batch = Arrays.asList(first, red, second, portrait, missing);
        try {
            assertTrue(new File(missing.uri.getPath()).delete());
            List<PickGroups> groups = PickGroups.build(context, batch, count -> {});
            assertEquals(2, groups.size());
            assertFalse(groups.get(0).singles);
            assertEquals(Arrays.asList(first, second), groups.get(0).photos);
            assertTrue(groups.get(1).singles);
            assertEquals(Arrays.asList(red, portrait, missing), groups.get(1).photos);
        } finally {
            for (Photo p : batch) new File(p.uri.getPath()).delete();
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void oversizedBatchIsRejectedBeforeDecoding() throws Exception {
        PickGroups.build(context, java.util.Collections.nCopies(PickGroups.LIMIT + 1, new Photo()), n -> {});
    }

    @Test public void appAppearanceChangesSurfaceAndTextWithoutChangingAccentChoice() {
        SharedPreferences prefs = AlbumPalette.preferences(context);
        boolean had = prefs.contains(AlbumPalette.DARK), before = prefs.getBoolean(AlbumPalette.DARK, false);
        AlbumPalette selected = AlbumPalette.current(context);
        try {
            prefs.edit().putBoolean(AlbumPalette.DARK, false).apply();
            AlbumUi light = new AlbumUi(AlbumPalette.appearance(context));
            prefs.edit().putBoolean(AlbumPalette.DARK, true).apply();
            AlbumUi dark = new AlbumUi(AlbumPalette.appearance(context));
            assertTrue(Color.luminance(light.paper) > Color.luminance(light.ink));
            assertTrue(Color.luminance(dark.paper) < Color.luminance(dark.ink));
            assertNotEquals(light.surface, dark.surface);
            assertEquals(selected, AlbumPalette.current(context));
        } finally {
            if (had) prefs.edit().putBoolean(AlbumPalette.DARK, before).apply();
            else prefs.edit().remove(AlbumPalette.DARK).apply();
        }
    }
}
