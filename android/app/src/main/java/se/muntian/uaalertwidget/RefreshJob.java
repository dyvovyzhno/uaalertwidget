package se.muntian.uaalertwidget;

import android.app.ActivityManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.PowerManager;

/**
 * A refresh while Battery Saver is on. Android then gives an app that is not on screen no network, a tap on its widget
 * and the 5-minute tick included, unless the user allowed it background updates; an expedited job is the exception.
 * Without it the widget said "Offline" on a working connection until the app was opened.
 */
public class RefreshJob extends JobService {
    private static final int ID = 1;

    /** Starts the refresh, or returns false when an ordinary one will do or a job would not run either. */
    static boolean start(Context c) {
        if (Build.VERSION.SDK_INT < 31) return false;  // no expedited jobs before Android 12
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (!pm.isPowerSaveMode() || pm.isIgnoringBatteryOptimizations(c.getPackageName())) return false;
        if (c.getSystemService(ActivityManager.class).isBackgroundRestricted() || !online(c)) return false;
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(ID) != null) return true;  // waiting or running; scheduling it again would stop it
        // Only a job that asks for a network gets one in Battery Saver.
        return js.schedule(new JobInfo.Builder(ID, new ComponentName(c, RefreshJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS;
    }

    /**
     * Whether a job would find a network. Without one it would wait, and the widget would say "Refreshing" all that time
     * instead of "Offline". The active network does not tell: for an app without access there is none.
     */
    @SuppressWarnings("deprecation")  // the replacement is a callback, and the answer is needed at once
    private static boolean online(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        boolean dataSaver = cm.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && (!dataSaver || nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))) return true;
        }
        return false;
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                Refresher.refresh(getApplicationContext());
            } finally {
                jobFinished(params, false);
            }
        }, "refresh").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;  // the next tick is planned already
    }
}
