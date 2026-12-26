package app.tagsprig;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.storage.StorageManager;

import app.tagsprig.sync.ModelLink;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import javax.net.ssl.HttpsURLConnection;

/** The private, optional pack is committed only after both parts match the embedded manifest. */
public final class EnhanceModel {
    static final long SIZE = 190951944L;
    static final String MODEL = "model_quantized.onnx", VOCAB = "vocab.txt";
    private static final String[] NAMES = {MODEL, VOCAB};
    private static final Semaphore USE = new Semaphore(1);

    private EnhanceModel() { }

    private static File directory(Context context) {
        return new File(context.getNoBackupFilesDir(), "Chinese-CLIP-v1");
    }

    private static File staging(Context context) {
        return new File(context.getNoBackupFilesDir(), "Chinese-CLIP-v1.install");
    }

    public static boolean ready(Context context) {
        // A directory only appears after atomic commit. Allow removal even after file corruption.
        return directory(context).isDirectory();
    }

    private static String[][] manifest(Context context) throws IOException {
        String[][] parts = new String[NAMES.length][];
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("enhance.tsv"), StandardCharsets.UTF_8))) {
            long total = 0;
            for (int i = 0; i < parts.length; i++) {
                String line = reader.readLine();
                String[] fields = line == null ? new String[0] : line.split("\t");
                if (fields.length != 4 || !fields[0].equals(NAMES[i]) || !fields[1].matches("[1-9][0-9]{0,9}")
                        || !fields[2].matches("[a-f0-9]{64}") || !fields[3].startsWith("https://"))
                    throw new IOException("增强包清单无效");
                total += Long.parseLong(fields[1]);
                parts[i] = fields;
            }
            if (total != SIZE) throw new IOException("增强包大小不一致");
        }
        return parts;
    }

    private static void check(BooleanSupplier active) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || !active.getAsBoolean())
            throw new InterruptedIOException("已取消");
    }

    private static Network wifi(Context context) throws IOException {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network network = manager.getActiveNetwork();
        NetworkCapabilities caps = manager.getNetworkCapabilities(network);
        if (network == null || caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
            throw new IOException("请连接 Wi-Fi 后下载，或从电脑导入");
        return network;
    }

    private static void download(Network network, URL url, long size, OutputStream target,
                                 LongConsumer progress, BooleanSupplier active) throws IOException {
        // Bind each redirect to the original Wi-Fi network. Never fall back to mobile data.
        for (int redirects = 0; redirects <= 6; redirects++) {
            check(active);
            if (!"https".equalsIgnoreCase(url.getProtocol())) throw new IOException("下载地址无效");
            HttpsURLConnection connection = (HttpsURLConnection) network.openConnection(url);
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("Accept-Encoding", "identity");
                int status = connection.getResponseCode();
                String location = connection.getHeaderField("Location");
                if (status >= 300 && status < 400 && location != null) {
                    url = new URL(url, location);
                    continue;
                }
                if (status != 200) throw new IOException("下载失败，可改用电脑导入");
                long length = connection.getContentLengthLong();
                if (length >= 0 && length != size) throw new IOException("增强包文件大小不符");
                try (InputStream input = connection.getInputStream()) {
                    copy(input, target, size, progress, active);
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("下载重定向过多，请改用电脑导入");
    }

    private static void copy(InputStream input, OutputStream output, long size, LongConsumer progress,
                             BooleanSupplier active) throws IOException {
        byte[] buffer = new byte[65536];
        long count = 0;
        for (;;) {
            check(active);
            int n = input.read(buffer);
            if (n < 0) break;
            count += n;
            if (count > size) throw new IOException("增强包文件过大");
            output.write(buffer, 0, n);
            progress.accept(count);
        }
        if (count != size) throw new IOException("增强包文件不完整");
    }

    private static void verify(MessageDigest hash, String expected) throws IOException {
        StringBuilder actual = new StringBuilder(64);
        for (byte b : hash.digest()) actual.append(Integer.toHexString(256 + (b & 255)), 1, 3);
        if (!expected.contentEquals(actual)) throw new IOException("增强包校验失败，请重新获取");
    }

    private static void lock() throws IOException {
        if (!USE.tryAcquire()) throw new IOException("增强包正在使用，请稍后重试");
    }

    public static void install(Context context, boolean fromPc, LongConsumer progress,
                               BooleanSupplier active) throws Exception {
        File temp = staging(context);
        lock();
        try {
            if (ready(context)) return;
            clear(temp);
            check(active);
            StorageManager storage = context.getSystemService(StorageManager.class);
            if (storage.getAllocatableBytes(storage.getUuidForPath(context.getNoBackupFilesDir())) < SIZE + 8388608L)
                throw new IOException("存储空间不足，请留出约 200 MB");
            Network network = fromPc ? null : wifi(context);
            String[][] parts = manifest(context);
            Files.createDirectory(temp.toPath());
            long completed = 0;
            for (int i = 0; i < parts.length; i++) {
                check(active);
                String[] part = parts[i];
                long size = Long.parseLong(part[1]), offset = completed;
                LongConsumer report = bytes -> progress.accept(offset + bytes);
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                try (FileOutputStream file = new FileOutputStream(new File(temp, part[0]));
                     DigestOutputStream output = new DigestOutputStream(file, hash)) {
                    if (fromPc) ModelLink.fetch(context, i, size, output, report, active);
                    else download(network, new URL(part[3]), size, output, report, active);
                    verify(hash, part[2]);
                }
                completed += size;
            }
            check(active);
            Files.move(temp.toPath(), directory(context).toPath(), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            try { clear(temp); } finally { USE.release(); }
        }
    }

    // Hold a single lease through inference to bound native memory and exclude concurrent removal.
    static File openVerified(Context context) throws Exception {
        lock();
        boolean success = false;
        try {
            File folder = directory(context);
            for (String[] part : manifest(context)) {
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                File file = new File(folder, part[0]);
                if (file.length() != Long.parseLong(part[1])) throw new IOException("增强包不完整，请移除后重新获取");
                try (InputStream input = new FileInputStream(file)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = input.read(buffer)) >= 0;) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消");
                        hash.update(buffer, 0, n);
                    }
                }
                verify(hash, part[2]);
            }
            success = true;
            return folder;
        } finally {
            if (!success) USE.release();
        }
    }

    static void release() { USE.release(); }

    // A killed process may have left a partial download. Never touch a live install.
    static void discardInterrupted(Context context) {
        if (!USE.tryAcquire()) return;
        try { clear(staging(context)); }
        catch (IOException ignored) { /* install() retries cleanup and reports failure. */ }
        finally { USE.release(); }
    }

    private static void clear(File directory) throws IOException {
        if (!directory.exists()) return;
        for (String name : NAMES) Files.deleteIfExists(new File(directory, name).toPath());
        Files.deleteIfExists(directory.toPath());
    }

    static void remove(Context context) throws IOException {
        lock();
        try {
            clear(directory(context));
            clear(staging(context));
            SemanticEngine.clearCache();
        } finally {
            USE.release();
        }
    }
}
