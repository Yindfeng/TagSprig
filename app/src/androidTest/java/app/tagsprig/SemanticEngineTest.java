package app.tagsprig;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class SemanticEngineTest {
    @Test public void separateStrongAndWeakCandidates() {
        assertTrue(SemanticEngine.nearBest(.44f, .43f, false));
        assertFalse(SemanticEngine.nearBest(.44f, .36f, false));
        assertTrue(SemanticEngine.nearBest(.9f, .83f, true));
        assertFalse(SemanticEngine.nearBest(.9f, .70f, true));
    }

    @Test public void interruptedAndCorruptPack() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root = Files.createTempDirectory(app.getCacheDir().toPath(), "pack-test").toFile();
        Context context = new android.content.ContextWrapper(app) {
            @Override public File getNoBackupFilesDir() { return root; }
        };
        File folder = new File(root, "Chinese-CLIP-v1");
        File partial = new File(root, "Chinese-CLIP-v1.install");
        try {
            assertFalse(EnhanceModel.ready(context));
            assertTrue(partial.mkdir());
            assertTrue(new File(partial, EnhanceModel.MODEL).createNewFile());
            EnhanceModel.discardInterrupted(context);
            assertFalse(partial.exists());
            try {
                EnhanceModel.install(context, false, n -> fail("No bytes expected"), () -> false);
                fail("Should not download after cancellation");
            } catch (java.io.InterruptedIOException expected) { assertFalse(EnhanceModel.ready(context)); }
            assertTrue(folder.mkdir());
            assertTrue(new File(folder, EnhanceModel.MODEL).createNewFile());
            try {
                EnhanceModel.openVerified(context);
                EnhanceModel.release();
                fail("Corrupt file accepted");
            } catch (IOException expected) { assertTrue(folder.exists()); }
            EnhanceModel.remove(context);
            assertFalse(EnhanceModel.ready(context));
        } finally {
            EnhanceModel.remove(context);
            Files.deleteIfExists(root.toPath());
        }
    }

    @Test public void offlineRankingOnPublicFixtures() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assumeTrue("Optional emulator test requires an installed pack", EnhanceModel.ready(context)
                && (Build.HARDWARE.startsWith("ranchu") || Build.HARDWARE.startsWith("goldfish")));
        Map<String, float[]> images = new LinkedHashMap<>();
        try (SemanticEngine engine = new SemanticEngine(context)) {
            try {
                EnhanceModel.remove(context);
                fail("Removal during inference must be blocked");
            } catch (IOException expected) { assertTrue(EnhanceModel.ready(context)); }
            for (String name : new String[]{"apple.jpg","formal-portrait.jpg","冰川湖.jpg","湖畔秋色.jpg",
                    "林中瀑布.jpg","山湖倒影.jpg","山间花甸.jpg","崖上的山羊.jpg"}) {
                File image = File.createTempFile("fixture-", ".jpg", context.getCacheDir());
                try (InputStream stream = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(name)) {
                    Files.copy(stream, image.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    GalleryLibrary.Photo p = new GalleryLibrary.Photo();
                    p.uri = Uri.fromFile(image);
                    p.identity = image.getName();
                    float[] vector = engine.image(p);
                    assertEquals(512, vector.length);
                    assertSame(vector, engine.image(p));
                    assertEquals(1.0f, SemanticEngine.similarity(vector, vector), .001f);
                    images.put(name, vector);
                    if (name.equals("apple.jpg")) {
                        p.modified++;
                        assertNotSame(vector, engine.image(p));
                        assertEquals(1f, SemanticEngine.similarity(vector, engine.image(p.uri)), .001f);
                    }
                } finally { Files.deleteIfExists(image.toPath()); }
            }
            for (String[] pair : new String[][]{{"苹果","apple.jpg"}, {"人物肖像","formal-portrait.jpg"},
                    {"瀑布","林中瀑布.jpg"}, {"山羊","崖上的山羊.jpg"}, {"冰川","冰川湖.jpg"},
                    {"秋天","湖畔秋色.jpg"}, {"山间的花朵","山间花甸.jpg"}, {"宇航员","formal-portrait.jpg"}}) {
                float[] query = engine.text(pair[0]);
                String first = "";
                float best = -Float.MAX_VALUE;
                for (Map.Entry<String,float[]> image : images.entrySet()) {
                    float score = SemanticEngine.similarity(query, image.getValue());
                    if (score > best) { first = image.getKey(); best = score; }
                }
                assertEquals(pair[0], pair[1], first);
            }
        } finally { SemanticEngine.clearCache(); }
    }
}
