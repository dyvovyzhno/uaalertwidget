package se.muntian.uaalertwidget;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

/**
 * Every active alert in Ukraine and how new the list is. It comes from siren.pp.ua; only when the mirror does not
 * answer, or answers with a list it has stopped updating, from the app's own server, which asks Ukraine Alarm itself
 * (alertsNow in firebase/functions). An old list never passes for the current state: {@link #at} says how old it is,
 * and the widget shows "data as of" from there on.
 */
final class LiveList {
    private static final String TAG = "UAAW";
    /** The mirror renews its list every few seconds; one older than this means it lost its own source. */
    static final long MIRROR_MAX_AGE = 3 * AlertState.MIN;
    /** The server gives out nothing older than about 3 minutes; this refuses what some cache on the way kept longer. */
    static final long SERVER_MAX_AGE = 5 * AlertState.MIN;
    /** Even when the time is nearly up, a request gets this long. */
    private static final long LEAST_MS = 6_000;

    final JSONArray list;
    /** When the list was current, by the phone's clock. */
    final long at;
    /** From siren.pp.ua; false when from the app's own server. */
    final boolean mirror;

    LiveList(JSONArray list, long at, boolean mirror) {
        this.list = list;
        this.at = at;
        this.mirror = mirror;
    }

    /** Where a list comes from, given the most time it may take. */
    interface Source {
        LiveList get(long maxMs) throws Exception;
    }

    /** The current list, or null when neither source has one. */
    static LiveList fetch(long deadline) {
        return fetch(SirenApi::active, LiveList::fromServer, deadline);
    }

    static LiveList fetch(Source mirror, Source server, long deadline) {
        LiveList m = null;
        try {
            // Half the time at most, so that a mirror that hangs leaves the server its turn, also after a push.
            m = mirror.get(Math.max(LEAST_MS, (deadline - System.currentTimeMillis()) / 2));
            if (System.currentTimeMillis() - m.at <= MIRROR_MAX_AGE) return m;
            Log.w(TAG, "alerts: siren.pp.ua is behind");
        } catch (Exception e) {
            Log.w(TAG, "alerts: " + e);
        }
        try {
            LiveList s = server.get(Math.max(LEAST_MS, deadline - System.currentTimeMillis()));
            if (m == null || s.at > m.at) return s;
        } catch (Exception e) {
            Log.w(TAG, "alerts, own server: " + e);
        }
        return m;
    }

    private static LiveList fromServer(long maxMs) throws IOException, JSONException {
        Http.Answer a = Http.get(BuildConfig.FALLBACK_URL, maxMs);
        return fromServer(a.body, a.date, System.currentTimeMillis());
    }

    /** The mirror's answer. Its age header (seconds) counts only when the list is really behind. */
    static LiveList fromMirror(String body, String snapshotAge, long now) throws IOException, JSONException {
        long age = 0;
        try {
            if (snapshotAge != null) age = (long) (Double.parseDouble(snapshotAge) * 1000);
        } catch (NumberFormatException ignored) {
        }
        return new LiveList(notEmpty(new JSONArray(body)), age > MIRROR_MAX_AGE ? now - age : now, true);
    }

    /**
     * The own server's answer, {"at": ms, "alerts": [...]}. Its age is told by the server's clock (date, the answer's
     * Date header), so a phone with a wrong clock neither refuses a good list nor trusts an old one.
     */
    static LiveList fromServer(String body, long date, long now) throws IOException, JSONException {
        JSONObject o = new JSONObject(body);
        long age = Math.max(0, (date > 0 ? date : now) - o.getLong("at"));
        if (age > SERVER_MAX_AGE) throw new IOException("a list " + age / 1000 + " s old");
        return new LiveList(notEmpty(o.getJSONArray("alerts")), now - age, false);
    }

    /** Some occupied areas are always on alert, so an empty list is a broken answer, not all clear everywhere. */
    private static JSONArray notEmpty(JSONArray list) throws IOException {
        if (list.length() == 0) throw new IOException("an empty list");
        return list;
    }

    /**
     * Whether a place's saved state is from newer data. The server's list can be a minute old, so right after the
     * mirror stops answering it may still have an alert whose end the phone has already shown. A saved time ahead of
     * the clock does not count: the clock was set back.
     */
    boolean olderThan(AlertState saved, long now) {
        return saved.on >= 0 && at < saved.checked && saved.checked <= now;
    }
}