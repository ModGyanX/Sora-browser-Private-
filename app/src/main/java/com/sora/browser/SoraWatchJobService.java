package com.sora.browser;

import android.app.job.JobParameters;
import android.app.job.JobService;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Periodic Page Watcher job. Scheduled by {@link SoraV12#schedule} at the
 * smallest active watcher interval; each run checks the watchers that are
 * actually due and posts a notification for any page that changed.
 *
 * <p>Manifest needs:
 * <pre>
 * &lt;service android:name=".SoraWatchJobService"
 *     android:exported="true"
 *     android:permission="android.permission.BIND_JOB_SERVICE"/&gt;
 * </pre>
 * plus RECEIVE_BOOT_COMPLETED if the persisted schedule should survive reboot.
 */
public class SoraWatchJobService extends JobService {

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Thread worker;

    @Override
    public boolean onStartJob(final JobParameters params) {
        if (!running.compareAndSet(false, true)) {
            // A previous run is still checking; nothing more to do.
            jobFinished(params, false);
            return false;
        }
        worker = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    SoraV12.checkDueWatchers(SoraWatchJobService.this);
                } catch (Exception ignored) {
                    // A failed check must never crash the job; the next
                    // periodic run retries.
                } finally {
                    running.set(false);
                    try { jobFinished(params, false); } catch (Exception ignored) {}
                }
            }
        }, "sora-watch-job");
        worker.start();
        return true; // work continues on the background thread
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // Ask the system to reschedule: due watchers still need checking.
        // The worker thread is left to finish its current fetch; its
        // jobFinished call is harmless after a stop.
        return true;
    }
}
