package app.tagsprig.sync;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.EnhanceModel;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicit opt-in only. Pass -e modelPin <MODEL_PIN> from Receiver.Tests --serve-model. */
public class ModelTransferTest {
    @Test public void installFromPairedLoopback() throws Exception {
        String pin = InstrumentationRegistry.getArguments().getString("modelPin", "");
        assumeTrue("Requires the optional loopback test server", !pin.isEmpty());
        assertTrue(pin.matches("[0-9A-F]{64}"));
        assumeTrue("Only use an Android emulator", Build.HARDWARE.startsWith("ranchu")
                || Build.HARDWARE.startsWith("goldfish"));
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences current = ExportSync.settings(app);
        assumeTrue("Existing pairing must not be touched", !current.contains("pin")
                && !current.contains("key") && !current.getBoolean("on",false));
        assumeTrue("Use a fresh emulator without an installed model", !EnhanceModel.ready(app));
        String isolated = "model-loopback-" + UUID.randomUUID();
        Context test = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("phone-link".equals(name) ? isolated : name,mode);
            }
        };
        try {
            String host = "10.0.2.2";
            try (PhoneLink pairing = new PhoneLink()) {
                pairing.open(test,host,pin);
                String[] keys = pairing.pair(code -> assertEquals(10,code.replace(" ","").length()));
                assertEquals(pin,keys[0]);
                assertTrue(ExportSync.settings(test).edit().putString("pin",keys[0])
                        .putString("key",keys[1]).putString("host",host).commit());
            }
            long[] latest = {0};
            EnhanceModel.install(test,true,n -> {
                assertTrue(n >= latest[0]);
                latest[0] = n;
            },() -> true);
            assertTrue(latest[0] > 0);
            assertTrue(EnhanceModel.ready(app));
            assertFalse(current.contains("pin"));
            assertFalse(current.contains("key"));
        } finally {
            // Keep only the verified, installed model for subsequent search tests.
            app.deleteSharedPreferences(isolated);
        }
    }
}
