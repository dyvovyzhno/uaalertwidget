package se.muntian.uaalertwidget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** The widget's entry points: Android's widget events, a tap, the 5-minute tick, a reboot, an app update or a new language. */
public class AlertWidgetProvider extends AppWidgetProvider {
    static final String ACTION_REFRESH = "se.muntian.uaalertwidget.REFRESH";
    static final String ACTION_TICK = "se.muntian.uaalertwidget.TICK";

    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (ACTION_REFRESH.equals(a)) {
            WidgetRenderer.renderAll(context, true);
            if (!RefreshJob.start(context)) refreshAsync(context);
        } else if (ACTION_TICK.equals(a)) {
            // The next tick first: a job may wait for long, and without ticks old data would go on looking current.
            Refresher.schedule(context);
            // After a long sleep the widget still shows what it did then: old data turns gray before the requests, which may hang.
            WidgetRenderer.renderAll(context, false);
            if (!RefreshJob.start(context)) refreshAsync(context);
        } else if (Intent.ACTION_LOCALE_CHANGED.equals(a)) {
            // Widgets and the names in Android's notification settings follow the phone's language.
            WidgetRenderer.renderAll(context, false);
            Notifier.resync(context);
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            // Alarms do not survive a reboot: start the 5-minute cycle again.
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) Updater.cleanup(context);
            WidgetRenderer.renderAll(context, false);
            refreshAsync(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] ids) {
        WidgetRenderer.renderAll(context, false);
        if (!RefreshJob.start(context)) refreshAsync(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager mgr, int id, Bundle opts) {
        WidgetRenderer.render(context, mgr, id, false);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        for (int id : ids) Region.forget(context, id);
    }

    @Override
    public void onEnabled(Context context) {
        Refresher.schedule(context);
    }

    @Override
    public void onDisabled(Context context) {
        // The last widget is gone; refreshes go on only for notifications and the tile.
        if (!Refresher.wanted(context)) Refresher.cancel(context);
    }

    /**
     * Within the broadcast. In Battery Saver it has network only for a reboot and an app update, which Android lets
     * through for a few seconds; the rest, the tick included, goes through {@link RefreshJob}.
     */
    private void refreshAsync(Context context) {
        final PendingResult pr = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                Refresher.refresh(app);
            } finally {
                pr.finish();
            }
        }, "refresh").start();
    }
}
