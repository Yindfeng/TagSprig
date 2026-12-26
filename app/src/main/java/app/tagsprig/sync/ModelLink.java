package app.tagsprig.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Pull one allowlisted file. Caller owns the staging stream and verifies its digest before use. */
public final class ModelLink {
    private ModelLink() { }

    public static void fetch(Context context, int part, long size, OutputStream output,
                             LongConsumer progress, BooleanSupplier active) throws Exception {
        if (part < 0 || part >= 8 || size <= 0 || size > (1L << 30))
            throw new IOException("模型文件信息不正确");
        if (!active.getAsBoolean()) throw new InterruptedIOException("已取消");
        SharedPreferences prefs = ExportSync.settings(context);
        String pin = prefs.getString("pin", "");
        String host = prefs.getString("host", "");
        String key = prefs.getString("key", "");
        if (pin.length() != 64 || host.isEmpty() || key.isEmpty())
            throw new IOException("请先在「电脑同步」里配对 Windows 电脑");
        byte[] secret;
        try { secret = Base64.decode(key, Base64.DEFAULT); }
        catch (IllegalArgumentException ex) { throw new IOException("请重新配对电脑", ex); }
        if (secret.length != 32) throw new IOException("请重新配对电脑");

        // Own a separate socket so canceling a download cannot interrupt photo transfers.
        Thread owner = Thread.currentThread();
        BooleanSupplier running = () -> !owner.isInterrupted() && active.getAsBoolean()
                && key.equals(prefs.getString("key", "")) && pin.equals(prefs.getString("pin", ""));
        try (PhoneLink link = new PhoneLink()) {
            ScheduledExecutorService monitor = Executors.newSingleThreadScheduledExecutor();
            try {
                // Also release a blocked connect, handshake or read when the user cancels.
                monitor.scheduleWithFixedDelay(() -> {
                    if (!running.getAsBoolean()) link.close();
                }, 250, 250, TimeUnit.MILLISECONDS);
                link.open(context, host, pin);
                if (!running.getAsBoolean()) throw new InterruptedIOException("已取消");
                receive(link.model(secret, part), size, output, progress, running);
            } catch (IOException ex) {
                if (!running.getAsBoolean()) throw new InterruptedIOException("已取消");
                throw ex;
            } finally {
                monitor.shutdownNow();
            }
        }
    }

    static void receive(DataInputStream input, long size, OutputStream output,
                        LongConsumer progress, BooleanSupplier active) throws IOException {
        long received = input.readLong();
        if (received == 0) throw new IOException("电脑暂时无法提供该模型，请检查模型文件或稍后重试");
        if (received != size) throw new IOException("两端的模型文件版本不匹配");
        byte[] buffer = new byte[65536];
        for (long done = 0; done < size;) {
            if (!active.getAsBoolean()) throw new InterruptedIOException("已取消");
            int n = input.read(buffer, 0, (int)Math.min(size - done, buffer.length));
            if (n <= 0) throw new EOFException("模型传输中断，请重试");
            if (!active.getAsBoolean()) throw new InterruptedIOException("已取消");
            output.write(buffer, 0, n);
            done += n;
            progress.accept(done);
        }
        if (!active.getAsBoolean()) throw new InterruptedIOException("已取消");
    }
}
