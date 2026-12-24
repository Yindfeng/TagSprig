package app.tagsprig;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import app.tagsprig.GalleryLibrary.Photo;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** One serial queue per application. An interrupted pass resumes from persisted results. */
final class SmartEngine {
    interface Listener {
        void update(Snapshot result);
        void status(String text);
    }
    static final class Snapshot {
        final Map<String,List<Photo>> matches = new LinkedHashMap<>();
        final Map<String,String> names = new HashMap<>();
        final Set<String> folders = new TreeSet<>();
        int missing, failed, count, scans;
        Snapshot(List<SmartRule> rules) {
            for (SmartRule rule : rules) matches.put(rule.id,new ArrayList<>());
        }
    }

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicInteger generation = new AtomicInteger();
    private static final String PREFS = "smart-scan";
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS,0); }
    static boolean paused(Context c) { return prefs(c).getBoolean("paused",false); }
    static void stop(Context c, boolean cancel) {
        generation.incrementAndGet();
        SharedPreferences.Editor state = prefs(c).edit().putBoolean("paused",!cancel);
        if (cancel) state.putBoolean("past",false).putBoolean("retry",false);
        state.apply();
    }
    static void clear(Context c, Runnable done) {
        Context app = c.getApplicationContext();
        stop(app,true);
        WORK.execute(() -> {
            app.deleteDatabase(SmartIndex.NAME);
            MAIN.post(done);
        });
    }

    static boolean granted(Context c,String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
    static boolean readPhotos(Context c) {
        return granted(c,Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE)
                || (Build.VERSION.SDK_INT >= 34 && granted(c,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED));
    }

    static void refresh(Context context, List<Photo> photos, Listener listener) {
        Context app = context.getApplicationContext();
        List<SmartRule> rules = SmartRule.load(app);
        if (rules.isEmpty() && listener == null) return;
        int ticket = generation.incrementAndGet();
        java.lang.ref.WeakReference<Listener> callback = new java.lang.ref.WeakReference<>(listener);
        WORK.execute(() -> {
            if (generation.get()!=ticket) return;
            java.util.function.Consumer<String> progress = message -> MAIN.post(() -> {
                Listener l = callback.get();
                if (generation.get()==ticket && l!=null) l.status(message);
            });
            try (SmartIndex db = new SmartIndex(app); SmartVision vision = new SmartVision()) {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                List<Photo> all = new ArrayList<>(photos);
                if (callback.get()!=null && prefs(app).getBoolean("videos",false)) addVideos(app,all);
                if (generation.get()!=ticket) return;
                Snapshot result = new Snapshot(rules);
                boolean ai = false;
                for (SmartRule rule : rules) ai |= rule.needs()!=0;
                SharedPreferences state = prefs(app);
                boolean past = state.getBoolean("past",false), retry = state.getBoolean("retry",false);
                boolean paused = paused(app);
                String scope = (readPhotos(app) ? "media" : "private") + "/" +
                        granted(app,Manifest.permission.READ_MEDIA_IMAGES) + "/" + PhotoFolder.current(app);
                if (ai && !scope.equals(state.getString("permissionScope",null))) {
                    if (state.contains("permissionScope")) {
                        past = false;
                        retry = false;
                        state.edit().putBoolean("past",false).putBoolean("retry",false).apply();
                    }
                    // Never treat a newly granted library as a batch of new captures.
                    db.reconcile(all,false);
                    state.edit().putString("permissionScope",scope).apply();
                }
                if (ai || app.getDatabasePath(SmartIndex.NAME).exists()) db.reconcile(all,ai);
                LocalDate today = LocalDate.now();
                long lastUpdate = 0;
                int at = 0;
                for (Photo p : all) {
                    if (generation.get()!=ticket) return;
                    if (p.video) result.folders.add(p.folder);
                    SmartIndex.Row row = ai ? db.read(p) : new SmartIndex.Row();
                    SmartRule.Facts facts = row.facts;
                    int need = SmartIndex.required(rules,p,facts,today);
                    int work = (past || row.eligible ? need & ~facts.failed : 0)
                            | (retry ? need & facts.failed : 0);
                    if (!paused && work>0) {
                        // A keyword match can satisfy an OR rule before the vision model is loaded.
                        if ((work & SmartRule.OCR)!=0)
                            db.recognize(app,p,facts,SmartRule.OCR,vision,() -> generation.get()==ticket);
                        if ((work & SmartRule.VISUAL)!=0 &&
                                (SmartIndex.required(rules,p,facts,today) & SmartRule.VISUAL)!=0)
                            db.recognize(app,p,facts,SmartRule.VISUAL,vision,() -> generation.get()==ticket);
                        result.scans++;
                        need = SmartIndex.required(rules,p,facts,today);
                    }
                    if ((need & facts.failed)!=0) result.failed++;
                    else if (need!=0) result.missing++;
                    for (SmartRule rule : rules) {
                        if (rule.evaluate(p,facts,today)==-1) result.matches.get(rule.id).add(p);
                        if (rule.excluded.contains(p.identity)) result.names.put(p.identity,p.name);
                    }
                    if (++at%12==0) Thread.yield();
                    if (SystemClock.uptimeMillis()-lastUpdate>300) {
                        lastUpdate=SystemClock.uptimeMillis();
                        progress.accept("正在匹配  " + at + " / " + all.size() + "   ·   本轮识别 " + result.scans);
                    }
                }
                result.count = all.size();
                MAIN.post(() -> {
                    if (generation.get()!=ticket) return;
                    if (!paused) state.edit().putBoolean("past",false).putBoolean("retry",false).apply();
                    Listener target = callback.get();
                    if (target!=null) target.update(result);
                });
            } catch (RuntimeException problem) {
                progress.accept("读取失败，请检查权限后重试");
            }
        });
    }

    private static void addVideos(Context app,List<Photo> photos) {
        if (Build.VERSION.SDK_INT>=33 && !granted(app,Manifest.permission.READ_MEDIA_VIDEO)
                && !(Build.VERSION.SDK_INT>=34 && granted(app,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))) return;
        Uri collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] fields = {"_id","_display_name","datetaken","date_added","relative_path","generation_added","volume_name"};
        Map<String,String> versions = new HashMap<>();
        try (Cursor c = app.getContentResolver().query(collection,fields,"is_pending=0 AND is_trashed=0",null,null)) {
            while (c!=null && c.moveToNext()) {
                Photo p = new Photo();
                p.video = true;
                String volume = c.getString(6);
                p.uri = ContentUris.withAppendedId(MediaStore.Video.Media.getContentUri(volume),c.getLong(0));
                p.identity = p.uri+"/"+versions.computeIfAbsent(volume,v -> MediaStore.getVersion(app,v))+"/"+c.getLong(5);
                p.name = c.isNull(1) ? "视频" : c.getString(1);
                p.time = c.getLong(2)>0 ? c.getLong(2) : c.getLong(3)*1000L;
                p.folder = c.isNull(4) ? "系统相册" : c.getString(4);
                photos.add(p);
            }
            photos.sort((a,b) -> Long.compare(b.time,a.time));
        } catch (SecurityException lost) { /* Photo-only results remain available. */ }
    }
}
