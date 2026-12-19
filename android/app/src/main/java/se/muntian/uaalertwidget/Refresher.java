package se.muntian.uaalertwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import org.json.JSONArray;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fetches the state of every place in use, saves it, redraws the widgets and plans the next refresh. */
final class Refresher {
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
        long asked = System.currentTimeMillis();
        synchronized (LOCK) {
            if (lastStart >= asked) return;
            lastStart = System.currentTimeMillis();
            run(c, asked + BUDGET_MS);
        }
    }

    private static boolean fits(long deadline) {
        return System.currentTimeMillis() + Http.WORST_MS <= deadline;
    }

    private static void run(Context c, long deadline) {
        Map<String, Region> places = new LinkedHashMap<>();
        Region def = Region.byDefault(c);
        places.put(def.id, def);
        for (int id : WidgetRenderer.ids(c)) {
            Region r = Region.forWidget(c, id);
            places.put(r.id, r);
        }

        JSONArray active = null;
        try {
            active = SirenApi.active();
        } catch (Exception ignored) {
        }

        for (Region r : places.values()) {
            AlertState prev = AlertState.load(c, r.id);
            AlertState s;
            if (active == null) {
                s = prev;
                s.failed = true;
            } else {
                List<long[]> history = null;
                if (fits(deadline)) {
                    try {
                        history = SirenApi.history(r.id);
                    } catch (Exception ignored) {
                    }
                }
                try {
                    s = AlertState.compute(r, active, history, prev, System.currentTimeMillis());
                } catch (Exception e) {
                    s = prev;
                    s.failed = true;
                }
            }
            s.save(c, r.id);
        }
        AlertState.keepOnly(c, places.keySet());
        WidgetRenderer.renderAll(c, false);
        schedule(c);

        // Extras, only when online and there is time left.
        if (active == null) return;
        boolean named = false;
        for (Region r : places.values()) {
            if (Region.englishName(c, r.id) != null || !fits(deadline)) continue;
            try {
                Region.setEnglishName(c, r.id, SirenApi.englishName(r.id));
                named = true;
            } catch (Exception ignored) {
            }
        }
        if (named) WidgetRenderer.renderAll(c, false);  // a new place's name, for phones not in Ukrainian
        if (fits(deadline)) Updater.dailyCheck(c);
    }

    // ---------- the next refresh ----------

    static void schedule(Context c) {
        if (WidgetRenderer.ids(c).length == 0) return;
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
