package app.tagsprig.sync;

import android.app.job.*;
import android.content.*;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.util.*;

public final class SyncJob extends JobService {
    private final Set<JobParameters> active = Collections.synchronizedSet(new HashSet<>());
    // The system may batch a ready job for minutes. While this process is alive,
    // coalesce media changes locally as well. Neither mechanism keeps it alive.
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static ContentObserver observer;
    private static Runnable check;

    static synchronized void observe(Context context) {
        Context app = context.getApplicationContext();
        if (observer != null || !ExportSync.settings(app).getBoolean("on",false)) return;
        check = () -> refresh(app);
        ContentObserver candidate = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) {
                synchronized (SyncJob.class) {
                    if (observer != this) return;
                    main.removeCallbacks(check);
                    main.postDelayed(check,4500);
                }
            }
        };
        try {
            app.getContentResolver().registerContentObserver(MediaStore.AUTHORITY_URI,true,candidate);
            observer = candidate;
        } catch (SecurityException ignored) { check = null; }
    }

    static synchronized void stopObserving(Context context) {
        if (observer == null) return;
        context.getApplicationContext().getContentResolver().unregisterContentObserver(observer);
        main.removeCallbacks(check);
        observer = null;
        check = null;
    }

    public static void refresh(Context context) {
        Context c = context.getApplicationContext();
        if (!ExportSync.settings(c).getBoolean("on",false)) return;
        ExportSync.schedule(c);
        ExportSync.work.execute(() -> {
            if (!ExportSync.run(c, () -> true)) ExportSync.retry(c);
        });
    }

    @Override public boolean onStartJob(JobParameters job) {
        observe(this);
        active.add(job);
        ExportSync.work.execute(() -> {
            boolean ok = false;
            try { ok = ExportSync.run(getApplicationContext(), () -> active.contains(job)); }
            finally {
                if (active.remove(job)) {
                    boolean watch = job.getJobId() == ExportSync.CHANGE;
                    boolean retry = job.getJobId() == ExportSync.RETRY;
                    jobFinished(job, !ok && retry);
                    if (watch) ExportSync.watch(this);
                    if (!ok && !retry) ExportSync.retry(this);
                }
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) {
        active.remove(job);
        return ExportSync.settings(this).getBoolean("on",false);
    }

    public static final class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) ExportSync.schedule(context);
        }
    }
}
