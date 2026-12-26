package app.tagsprig.sync;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class ModelLinkTest {
    private static DataInputStream reply(long size, byte[] data) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(raw);
        out.writeLong(size);
        out.write(data);
        return new DataInputStream(new ByteArrayInputStream(raw.toByteArray()));
    }

    @Test public void fullTransferReportsCumulativeBytes() throws Exception {
        byte[] part = new byte[131075];
        new Random(18).nextBytes(part);
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        List<Long> progress = new ArrayList<>();
        ModelLink.receive(reply(part.length, part), part.length, sink, progress::add, () -> true);
        assertArrayEquals(part, sink.toByteArray());
        assertTrue(progress.size() > 1);
        long prior = 0;
        for (long n : progress) {
            assertTrue(n > prior);
            prior = n;
        }
        assertEquals(part.length, prior);
    }

    @Test public void unavailableWrongSizeOrUnpinnedNeverWrites() throws Exception {
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        for (long size : new long[]{0, -1, 3, Long.MAX_VALUE}) {
            try {
                ModelLink.receive(reply(size,new byte[4]), 4, sink, n -> fail(), () -> true);
                fail("Invalid model length accepted");
            } catch (IOException expected) { }
        }
        try (PhoneLink link = new PhoneLink()) {
            link.model(new byte[32], 0);
            fail("Unpinned connection accepted");
        } catch (IOException expected) { }
        assertEquals(0, sink.size());
    }

    @Test public void cancellationAndTruncationAreNotSuccess() throws Exception {
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        try {
            ModelLink.receive(reply(4,new byte[2]),4,sink,n -> {},() -> true);
            fail("Truncated model accepted");
        } catch (EOFException expected) { }
        sink.reset();
        try {
            ModelLink.receive(reply(131075,new byte[131075]),131075,sink,n -> {},() -> sink.size() == 0);
            fail("Cancellation ignored");
        } catch (InterruptedIOException expected) { }
        assertTrue(sink.size() > 0 && sink.size() < 131075);
    }
}
