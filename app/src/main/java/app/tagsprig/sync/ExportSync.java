package app.tagsprig.sync;

import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Only the user-selected folder or app and directory pair. */
final class ExportSync {
    static final int PERIODIC = 4156, CHANGE = 4157, RETRY = 4158;
    static final ExecutorService work = Executors.newSingleThreadExecutor();
    static final long LIMIT = 128L * 1024 * 1024;
    static volatile PhoneLink current;
    static SharedPreferences settings(Context c) { return c.getSharedPreferences("phone-link",0); }
    private static SharedPreferences ledger(Context c) { return c.getSharedPreferences("export-ledger",0); }

    static void schedule(Context c) {
        if (!settings(c).getBoolean("on",false)) return;
        SyncJob.observe(c);
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        ComponentName service = new ComponentName(c, SyncJob.class);
        if (jobs.getPendingJob(PERIODIC) == null)
            jobs.schedule(new JobInfo.Builder(PERIODIC, service).setPersisted(true)
                    .setPeriodic(15 * 60_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        if (jobs.getPendingJob(CHANGE) == null)
            watch(c);
    }

    static void watch(Context c) {
        if (!settings(c).getBoolean("on",false)) return;
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(CHANGE,new ComponentName(c,SyncJob.class))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(MediaStore.AUTHORITY_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(6000).setTriggerContentMaxDelay(30000)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
    }

    static void retry(Context c) {
        if (!settings(c).getBoolean("on",false)) return;
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        if (jobs.getPendingJob(RETRY) == null)
            jobs.schedule(new JobInfo.Builder(RETRY,new ComponentName(c,SyncJob.class))
                    .setMinimumLatency(30_000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(60_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }

    static void pause(Context c) {
        settings(c).edit().putBoolean("on",false).putString("run",UUID.randomUUID().toString()).apply();
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        SyncJob.stopObserving(c);
        jobs.cancel(PERIODIC);
        jobs.cancel(CHANGE);
        jobs.cancel(RETRY);
        PhoneLink link = current;
        if (link != null) link.close();
    }

    static String folder(Uri tree) {
        if (!"com.android.externalstorage.documents".equals(tree.getAuthority())) throw new IllegalArgumentException();
        String id = DocumentsContract.getTreeDocumentId(tree);
        int pos = id.indexOf(':');
        if (pos < 0 || pos == id.length()-1) throw new IllegalArgumentException();
        return id.substring(pos+1);
    }

    static final class Entry {
        final String id, version;
        final Uri uri;
        final long size, modified;
        Entry(Uri image, long size, long modified, long generation) {
            id = image.toString();
            uri = image;
            this.size = size;
            this.modified = modified;
            version = generation + "/" + modified + "/" + size;
        }
        Entry(Uri tree,String id,long size,long modified) {
            this.id = id;
            uri = DocumentsContract.buildDocumentUriUsingTree(tree,id);
            this.size = size;
            this.modified = modified;
            version = modified + "/" + size;
        }
    }

    static List<Entry> list(Context c, Uri tree) throws IOException {
        folder(tree);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
        String[] projection = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED, Document.COLUMN_MIME_TYPE};
        List<Entry> items = new ArrayList<>();
        try (Cursor cursor = c.getContentResolver().query(children,projection,null,null,null)) {
            if (cursor == null) throw new IOException();
            while (cursor.moveToNext()) {
                String name = cursor.getString(1), type = cursor.getString(4);
                if (type == null || !type.startsWith("image/") || name == null || name.startsWith(".")
                        || !name.toLowerCase(Locale.ROOT).matches(".+\\.(jpe?g|png|webp|heic|heif|avif)")) continue;
                items.add(new Entry(tree,cursor.getString(0),cursor.getLong(2),cursor.getLong(3)));
            }
        }
        return items;
    }

    static void baseline(Context c, Uri tree) throws IOException {
        if (PhotoSource.isSource(tree)) {
            PhotoSource.from(tree).start(c,ledger(c));
            return;
        }
        List<Entry> existing = list(c,tree);
        SharedPreferences.Editor update = ledger(c).edit().clear().putString("@tree",tree.toString());
        for (Entry e : existing) update.putString(e.id,e.version);
        if (!update.commit()) throw new IOException();
    }

    private static InputStream read(Context c, Uri uri) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException();
        return in;
    }

    static byte[] checksum(InputStream in,long size) throws IOException, GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536];
        int n;
        DataInputStream stream = new DataInputStream(in);
        stream.readFully(buffer,0,12);
        String head = new String(buffer,0,12,java.nio.charset.StandardCharsets.ISO_8859_1);
        if (!(head.startsWith("\u00ff\u00d8\u00ff") || head.startsWith("\u0089PNG\r\n\u001a\n")
                || (head.startsWith("RIFF") && head.endsWith("WEBP"))
                || head.startsWith("ftypheic",4) || head.startsWith("ftypheix",4)
                || head.startsWith("ftypmif1",4) || head.startsWith("ftypavif",4))) throw new IOException();
        digest.update(buffer,0,12);
        size -= 12;
        while ((n=in.read(buffer)) != -1) {
            if ((size -= n) < 0) throw new IOException();
            digest.update(buffer,0,n);
        }
        if (size != 0) throw new IOException();
        return digest.digest();
    }

    static boolean run(Context c, BooleanSupplier running) {
        SharedPreferences prefs = settings(c), seen = ledger(c);
        String run = prefs.getString("run",""), tree = prefs.getString("tree","");
        BooleanSupplier active = () -> running.getAsBoolean() && prefs.getBoolean("on",false)
                && run.equals(prefs.getString("run",""));
        if (!active.getAsBoolean()) return true;
        int pending = 0, skipped = 0;
        String status = "已检查，没有新成片";
        try {
            if (!tree.equals(seen.getString("@tree",""))) throw new SecurityException();
            String pin = prefs.getString("pin",null);
            if (pin == null) throw new SecurityException();
            List<Entry> items = PhotoSource.isSource(Uri.parse(tree))
                    ? PhotoSource.from(Uri.parse(tree)).sinceStart(c,seen) : list(c,Uri.parse(tree));
            items.removeIf(e -> e.version.equals(seen.getString(e.id,null)));
            pending = items.size();
            int sent = 0;
            for (Entry e : items) {
                if (!active.getAsBoolean()) return false;
                if (e.size < 12 || e.size > LIMIT) { skipped++; continue; }
                if (System.currentTimeMillis()-e.modified < 3000) continue;
                byte[] hash;
                try (InputStream input = read(c,e.uri)) { hash = checksum(input,e.size); }
                catch (IOException unreadable) { skipped++; continue; }
                if (!active.getAsBoolean()) return false;
                try (PhoneLink link = new PhoneLink()) {
                    current = link;
                    link.open(c,prefs.getString("host",""),pin);
                    try (InputStream input = read(c,e.uri)) {
                        link.send(android.util.Base64.decode(prefs.getString("key",""),0),input,e.size,hash,active);
                    }
                    if (!active.getAsBoolean()) return false;
                    seen.edit().putString(e.id,e.version).apply();
                    pending--;
                    prefs.edit().putLong("last",System.currentTimeMillis()).apply();
                    sent++;
                } finally { current = null; }
            }
            if (sent > 0) status = "已确认 " + sent + " 张";
            if (skipped > 0) status += " · " + skipped + " 张暂不可读或超出限制";
            if (pending > skipped) status += " · 等待文件写完";
        } catch (RuntimeException ex) {
            status = PhotoSource.isSource(Uri.parse(tree))
                    ? "无法读取成片。请检查相册权限或重新选择来源"
                    : "请重新选择并授权导出文件夹";
            return false;
        } catch (IOException | GeneralSecurityException ex) {
            status = "传输未完成，请检查 Wi-Fi、电脑接收和文件。稍后自动重试";
            return false;
        } finally {
            if (active.getAsBoolean()) prefs.edit().putInt("pending",pending).putString("status",status).apply();
        }
        return pending == skipped;
    }
}
