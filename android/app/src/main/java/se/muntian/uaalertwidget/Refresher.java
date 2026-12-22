package se.muntian.uaalertwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.util.Log;
import android.content.Intent;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Fetches the state of every watched place, saves it, notifies, redraws the widgets and plans the next refresh. */
final class Refresher {
    private static final String TAG = "UAAW";
    static final long EVERY = 5 * 60_000L;
    /**
     * A refresh started by a broadcast must finish within Android's 60 s limit. Requests that would not fit
     * in what is left are skipped: the history falls back to what was known, names and update checks wait.
     */
    private static final long BUDGET_MS = 45_000L;

    private static final Object LOCK = new Object();
    private static long lastStart;

    private Refresher() { }

    /**
     * Blocking; call off the main thread. When another refresh is already running, waits for it and skips its
     * own if that one started after this was asked for: its data is as new.
     */
    static void refresh(Context c) {
        refresh(c, BUDGET_MS);
    }

    /** The same with a shorter time limit, for a push. */
    static void refresh(Context c, long budgetMs) {
        long asked = System.currentTimeMillis();
        synchronized (LOCK) {
            if (lastStart >= asked) return;
            lastStart = System.currentTimeMillis();
            run(c, asked + budgetMs);
        }
    }

    private static boolean fits(long deadline) {
        return System.currentTimeMillis() + Http.WORST_MS <= deadline;
    }

    private static void run(Context c, long deadline) {
        Map<String, Region> places = new LinkedHashMap<>();
        for (Region r : Places.all(c)) places.put(r.id, r);
        Notifier.sync(c);

        LiveList live = LiveList.fetch(deadline);
        Overlay.Result active = null;
        if (live != null) {
            try {
                active = Overlay.apply(c, live.list, System.currentTimeMillis());
            } catch (Exception e) {
                Log.w(TAG, "overlay: " + e);
                active = new Overlay.Result(live.list);
            }
        }

        for (Region r : places.values()) {
            AlertState prev = AlertState.load(c, r.id);
            AlertState s;
            if (active == null) {
                s = prev;
                s.failed = true;
            } else if (live.olderThan(prev, System.currentTimeMillis()) && !active.changes(r.ids())) {
                s = prev;  // what is shown came from newer data than this list
                s.failed = false;
            } else {
                List<long[]> history = null;
                if (live.mirror && fits(deadline)) {  // only the mirror has it; without it the known one stays
                    try {
                        history = SirenApi.history(r.id);
                    } catch (Exception e) {
                        Log.w(TAG, "history " + r.id + ": " + e);
                    }
                }
                try {
                    s = AlertState.compute(r, active.list, history, prev, System.currentTimeMillis());
                    s.checked = live.at;
                } catch (Exception e) {
                    Log.w(TAG, "state " + r.id, e);
                    s = prev;
                    s.failed = true;
                }
            }
            s.save(c, r.id);
            Notifier.maybeNotify(c, r, prev, s);
        }
        AlertState.keepOnly(c, places.keySet());
        WidgetRenderer.renderAll(c, false);
        schedule(c);

        Set<String> topics = new HashSet<>();
        for (Region r : places.values()) topics.addAll(Arrays.asList(r.ids()));
        Push.sync(c, topics);

        // Extras, only when online and there is time left.
        if (active == null) return;
        boolean named = false;
        for (Region r : places.values()) {
            if (!live.mirror || Region.englishName(c, r.id) != null || !fits(deadline)) continue;
            try {
                Region.setEnglishName(c, r.id, SirenApi.englishName(r.id));
                named = true;
            } catch (Exception ignored) {
            }
        }
        if (named) {  // a new place's name, for phones not in Ukrainian
            WidgetRenderer.renderAll(c, false);
            Notifier.sync(c);
        }
        if (fits(deadline)) Updater.dailyCheck(c);
    }

    // ---------- the next refresh ----------

    /** Every 5 minutes while there is a widget or a place to notify about. */
    static void schedule(Context c) {
        if (WidgetRenderer.ids(c).length == 0 && !Notifier.anyOn(c)) return;
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + EVERY, tickIntent(c));
    }

    static void cancel(Context c) {
        c.getSystemService(AlarmManager.class).cancel(tickIntent(c));
    }

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, AlertWidgetProvider.class).setAction(AlertWidgetProvider.ACTION_TICK);
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
