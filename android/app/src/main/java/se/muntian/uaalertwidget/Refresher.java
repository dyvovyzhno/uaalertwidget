package se.muntian.uaalertwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.util.Log;
import android.content.Intent;
import android.os.SystemClock;

import org.json.JSONArray;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Plans the next refresh, then fetches the state of every watched place, saves it, notifies and redraws the widgets. */
final class Refresher {
    private static final String TAG = "UAAW";
    static final long EVERY = 5 * 60_000L;
    /**
     * A refresh started by a broadcast must finish within Android's 60 s limit. Requests that would not fit
     * in what is left are skipped: the history falls back to what was known, names and update checks wait.
     */
    private static final long BUDGET_MS = 45_000L;

    /** One refresh at a time. */
    private static final Object LOCK = new Object();
    /** Held while states are worked out, saved and told, never during a request, so a push need not wait for a refresh. */
    private static final Object STATE = new Object();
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
        // Before anything else: Android may end the app at any moment of the refresh, and then only this one is lost.
        schedule(c);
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
        Map<String, Region> places = watched(c);
        Notifier.sync(c);
        if (places.isEmpty()) {  // a new user has not chosen yet, or the last place was removed: nothing to ask for
            AlertState.keepOnly(c, places.keySet());
            Push.sync(c, new HashSet<>());
            AlertTile.update(c, false);  // it may still show the removed place
            return;
        }

        LiveList live = LiveList.fetch(deadline);
        if (live == null) {
            withoutList(c, places);
        } else {
            // First without the history, so that a notification waits for no more downloads.
            Set<String> left = fromList(c, places, live);
            WidgetRenderer.renderAll(c, false);
            for (Region r : places.values()) {
                List<long[]> history = null;
                if (live.mirror && fits(deadline)) {  // only the mirror has it; without it the known one stays
                    try {
                        history = SirenApi.history(r.id);
                    } catch (Exception e) {
                        Log.w(TAG, "history " + r.id + ": " + e);
                    }
                }
                if (history == null && !left.contains(r.id)) continue;
                synchronized (STATE) {
                    update(c, r, live, laidOver(c, live), history);
                }
            }
        }
        AlertState.keepOnly(c, places.keySet());
        WidgetRenderer.renderAll(c, false);

        Set<String> topics = new HashSet<>();
        for (Region r : places.values()) topics.addAll(Arrays.asList(r.ids()));
        Push.sync(c, topics);

        // Extras, only when online and there is time left.
        if (live == null) return;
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

    private static Map<String, Region> watched(Context c) {
        Map<String, Region> places = new LinkedHashMap<>();
        for (Region r : Places.all(c)) places.put(r.id, r);
        return places;
    }

    // ---------- the state of each place ----------

    /**
     * Every place from the list and the history already known. Returns the ones left for after their history: those
     * now clear whose last state is old or missing, since only the history says when their last alert ended.
     */
    private static Set<String> fromList(Context c, Map<String, Region> places, LiveList live) {
        Set<String> left = new HashSet<>();
        synchronized (STATE) {
            Overlay.Result active = laidOver(c, live);
            KnownList.save(c, active.list, live.at, places.values());
            for (Region r : places.values()) {
                AlertState prev = AlertState.load(c, r.id);
                boolean lost = prev.on < 0 || prev.old(System.currentTimeMillis());
                if (live.mirror && lost && !onAlert(r, active)) left.add(r.id);
                else update(c, r, live, active, null);
            }
        }
        return left;
    }

    private static boolean onAlert(Region r, Overlay.Result active) {
        try {
            return AlertState.compute(r, active.list, null, null, System.currentTimeMillis()).on == 1;
        } catch (Exception e) {
            return true;  // update() will find the same and say so
        }
    }

    private static Overlay.Result laidOver(Context c, LiveList live) {
        try {
            return Overlay.apply(c, live.list, System.currentTimeMillis());
        } catch (Exception e) {
            Log.w(TAG, "overlay: " + e);
            return new Overlay.Result(live.list);
        }
    }

    /** Works out one place's state, saves it and tells what changed. */
    private static void update(Context c, Region r, LiveList live, Overlay.Result active, List<long[]> history) {
        AlertState prev = AlertState.load(c, r.id);
        AlertState s;
        long got = active.newest(r.ids());
        if (live.olderThan(prev, System.currentTimeMillis()) && !active.changes(r.ids()) && got <= prev.checked) {
            s = prev;  // what is shown came from newer data than this list
            s.failed = false;
        } else {
            try {
                s = AlertState.compute(r, active.list, history, prev, System.currentTimeMillis());
                s.checked = Math.max(live.at, got);
            } catch (Exception e) {
                Log.w(TAG, "state " + r.id, e);
                s = prev;
                s.failed = true;
            }
        }
        s.save(c, r.id);
        Notifier.maybeNotify(c, r, prev, s);
    }

    /** No list from anywhere: what the pushes say, else what was known, marked as such. */
    private static void withoutList(Context c, Map<String, Region> places) {
        synchronized (STATE) {
            LiveList known = KnownList.load(c);
            List<Overlay.Entry> pushes = Overlay.kept(c);
            for (Region r : places.values()) {
                AlertState prev = AlertState.load(c, r.id);
                AlertState s = fromPushes(r, prev, known, pushes, System.currentTimeMillis());
                if (s == null) {
                    s = prev;
                    s.failed = true;
                }
                s.save(c, r.id);
                Notifier.maybeNotify(c, r, prev, s);
            }
        }
    }

    // ---------- a push ----------

    /**
     * Keeps what a push says and, when it raises the threat in a watched place, tells it at once, before any request:
     * those can take long or fail on a bad connection. The end of an alert waits for the refresh that follows, which
     * takes it from the push too when nothing answers ({@link #withoutList}).
     */
    static void push(Context c, Map<String, String> data) {
        synchronized (STATE) {
            long now = System.currentTimeMillis();
            Overlay.Entry e = Overlay.put(c, data, now);
            if (e == null) return;
            LiveList known = KnownList.load(c);
            List<Overlay.Entry> pushes = Overlay.kept(c);
            boolean changed = false;
            for (Region r : Places.all(c)) {
                if (!Arrays.asList(r.ids()).contains(e.region)) continue;
                AlertState prev = AlertState.load(c, r.id);
                AlertState s = fromPushes(r, prev, known, pushes, now);
                if (s == null || s.on != 1 || Notifier.eases(prev, s)) continue;
                s.save(c, r.id);
                Notifier.maybeNotify(c, r, prev, s);
                changed = true;
            }
            if (changed) WidgetRenderer.renderAll(c, false);
        }
    }

    /**
     * A place's state from pushes newer than the last one, laid over the last list fetched; null when there are none or
     * they are not enough. When that list is old, other alerts may have come and gone unseen since: a push can then
     * raise the threat, but not end or lower it. Pure, for tests.
     */
    static AlertState fromPushes(Region r, AlertState prev, LiveList known, List<Overlay.Entry> pushes, long now) {
        // Not older than a push is kept: every push since that list is still here to be laid over it.
        boolean recent = known != null && known.at <= now && now - known.at <= Overlay.TTL;
        try {
            Overlay.Result p = Overlay.patch(recent ? known.list : new JSONArray(), pushes, now);
            long got = p.newest(r.ids());
            if (got == 0 || got <= prev.checked) return null;
            AlertState s = AlertState.compute(r, p.list, null, prev, now);
            if (!recent && (s.on != 1 || Notifier.eases(prev, s))) return null;
            s.checked = got;
            return s;
        } catch (Exception e) {
            Log.w(TAG, "pushes " + r.id, e);
            return null;
        }
    }

    // ---------- the next refresh ----------

    /** Whether anything needs the regular checks: a widget with a place, a place to notify about or the tile. */
    static boolean wanted(Context c) {
        return !Places.onWidgets(c).isEmpty() || Notifier.anyOn(c) || AlertTile.watches(c);
    }

    /** Every 5 minutes while something needs it. */
    static void schedule(Context c) {
        if (!wanted(c)) return;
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
