package app.tagsprig.sync;

import android.app.job.*;
import android.content.*;
import java.util.*;

public final class SyncJob extends JobService {
    private final Set<JobParameters> active = Collections.synchronizedSet(new HashSet<>());
    public static void refresh(Context context) {
        Context c = context.getApplicationContext();
        if (!ExportSync.settings(c).getBoolean("on",false)) return;
        ExportSync.schedule(c);
        ExportSync.work.execute(() -> {
            if (!ExportSync.run(c, () -> true)) ExportSync.retry(c);
        });
    }

    @Override public boolean onStartJob(JobParameters job) {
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
