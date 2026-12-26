package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Alert state of one place: on alert when the place, its district or its oblast has an active alert.
 * Worked out by {@link #compute} from the live list and the place's history; text for it is in {@link AlertText}.
 */
final class AlertState {
    static final long MIN = 60_000L, DAY = 86_400_000L;
    /** Data older than this says nothing about now: it is shown as "no fresh data", never as the current state. */
    static final long STALE = 12 * MIN;

    /** -1 no data yet, 0 clear, 1 alert. */
    int on = -1;
    /** Alert type from the API: AIR, ARTILLERY, URBAN_FIGHTS, CHEMICAL, NUCLEAR... */
    String kind = "";
    /** "Red", "Yellow" or "" (air alerts only). */
    String level = "";
    /** When the current alert started, or when the last one ended. */
    long since;
    /** How new the data is: when it was fetched, or earlier when the source said it was older. */
    long checked;
    /** How long the last finished alert lasted. */
    long lastLen;
    /** The last refresh failed; the rest is from before. */
    boolean failed;
    /** Alert spans in the last 24 h, oldest first, as start,end pairs (end 0 = still on). */
    long[] spans = new long[0];

    /** The last refresh failed or the data is old: "data as of" goes with it. */
    boolean stale(long now) {
        return failed || old(now);
    }

    /** Too old to stand for the current state. */
    boolean old(long now) {
        return checked > 0 && now - checked > STALE;
    }

    /** An air alert is on, whatever else is. */
    boolean air() {
        return on == 1 && "AIR".equals(kind);
    }

    int count24() {
        return spans.length / 2;
    }

    long total24(long now) {
        long t = 0;
        for (int i = 0; i + 1 < spans.length; i += 2) t += (spans[i + 1] == 0 ? now : spans[i + 1]) - spans[i];
        return t;
    }

    // ---------- working it out ----------

    /**
     * The state of a place now.
     *
     * @param active  every active alert in Ukraine ({@link LiveList})
     * @param history the place's past alerts ({@link SirenApi#history}), or null when that request failed:
     *                then what was known before is kept, so a failed request never reads as "no alerts"
     * @param prev    the state saved last time, or null
     */
    static AlertState compute(Region region, JSONArray active, List<long[]> history, AlertState prev, long now) throws JSONException {
        Set<String> chain = new HashSet<>(Arrays.asList(region.ids()));
        AlertState s = new AlertState();
        s.checked = now;

        List<JSONObject> mine = new ArrayList<>();
        long regionUpdate = 0;
        for (int i = 0; i < active.length(); i++) {
            JSONObject r = active.getJSONObject(i);
            String id = r.optString("regionId");
            if (region.id.equals(id)) regionUpdate = SirenApi.time(r.optString("lastUpdate"));
            if (!chain.contains(id)) continue;
            JSONArray al = r.optJSONArray("activeAlerts");
            if (al != null) for (int j = 0; j < al.length(); j++) mine.add(al.getJSONObject(j));
        }
        s.on = mine.isEmpty() ? 0 : 1;

        // The main alert is the air one if there is one; the level counts on air alerts only.
        JSONObject main = null;
        boolean red = false, yellow = false, other = false;
        long start = Long.MAX_VALUE, airStart = Long.MAX_VALUE;
        for (JSONObject a : mine) {
            boolean air = "AIR".equals(a.optString("type"));
            if (!air) other = true;
            if (main == null || (air && !"AIR".equals(main.optString("type")))) main = a;
            JSONArray lv = a.optJSONArray("activeAlertLevels");
            if (lv != null) for (int j = 0; j < lv.length(); j++) {
                JSONObject l = lv.getJSONObject(j);
                if (air && "Red".equals(l.optString("alertLevel"))) red = true;
                if (air && "Yellow".equals(l.optString("alertLevel"))) yellow = true;
                long t = SirenApi.time(l.optString("createdAt"));
                if (t > 0) start = Math.min(start, t);
                if (t > 0 && air) airStart = Math.min(airStart, t);
            }
            if (lv == null || lv.length() == 0) {
                long t = SirenApi.time(a.optString("lastUpdate"));
                if (t > 0) start = Math.min(start, t);
                if (t > 0 && air) airStart = Math.min(airStart, t);
            }
        }
        s.kind = main != null ? main.optString("type", "") : "";
        s.level = red ? "Red" : yellow ? "Yellow" : "";

        boolean known = history != null;
        boolean prevKnown = prev != null && prev.on >= 0, prevOld = prevKnown && prev.old(now);
        List<long[]> past = known ? history : prevKnown ? prev.spanList() : new ArrayList<>();

        // Join everything that overlaps or touches into spans, oldest first.
        List<long[]> all = new ArrayList<>();
        if (s.on == 1 && start != Long.MAX_VALUE) all.add(new long[]{start, now});
        for (long[] p : past) {
            long end = p[1];
            if (end == 0) {
                // Still on in the history but not in the live list: it has just ended. The history catches up
                // a little later; until then keep the end time first seen, so "clear since" does not move.
                // Without the history, an alert last seen long ago may not be the one on now: it counts up to then.
                end = s.on == 1 ? (!known && prevOld ? prev.checked : now) : prevKnown && prev.on == 0 && prev.since > p[0] ? prev.since : now;
            }
            all.add(new long[]{p[0], Math.max(p[0], end)});
        }
        all.sort((x, y) -> Long.compare(x[0], y[0]));
        List<long[]> merged = new ArrayList<>();
        for (long[] p : all) {
            long[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (last != null && p[0] <= last[1] + MIN) last[1] = Math.max(last[1], p[1]);
            else merged.add(new long[]{p[0], p[1]});
        }

        if (s.on == 1) {
            // The ongoing span: the merged one that reaches now, else the start of the live alert.
            long[] cur = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            s.since = start != Long.MAX_VALUE ? start : now;
            if (cur != null && cur[1] >= now - MIN && cur[0] < s.since) s.since = cur[0];
            if (other && airStart != Long.MAX_VALUE) {
                // An air alert next to another threat, which near the front may last for weeks: the air alert is the
                // one shown, so its own start is told. The spans do not say which is which, the state before does.
                s.since = prevKnown && !prevOld && prev.air() && prev.since > 0 ? Math.min(prev.since, airStart) : airStart;
            }
        } else {
            long ended = 0;
            for (long[] p : merged) ended = Math.max(ended, p[1]);
            if (ended == 0) ended = !known && prevKnown && prev.on == 0 ? prev.since : regionUpdate;
            s.since = ended;
        }

        s.lastLen = !known && prevKnown ? prev.lastLen : 0;
        for (int i = merged.size() - 1; i >= 0; i--) {
            long[] p = merged.get(i);
            if (s.on == 0 || p[1] < now - MIN) { s.lastLen = p[1] - p[0]; break; }
        }

        List<Long> out = new ArrayList<>();
        long from = now - DAY;
        for (long[] p : merged) {
            if (p[1] <= from) continue;
            out.add(Math.max(p[0], from));
            boolean ongoing = s.on == 1 && p[1] >= now - MIN;
            out.add(ongoing ? 0L : p[1]);
        }
        s.spans = new long[out.size()];
        for (int i = 0; i < out.size(); i++) s.spans[i] = out.get(i);
        return s;
    }

    private List<long[]> spanList() {
        List<long[]> l = new ArrayList<>();
        for (int i = 0; i + 1 < spans.length; i += 2) l.add(new long[]{spans[i], spans[i + 1]});
        return l;
    }

    // ---------- storage ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("alert", Context.MODE_PRIVATE);
    }

    static AlertState load(Context c, String regionId) {
        SharedPreferences p = prefs(c);
        String k = key(regionId);
        AlertState s = new AlertState();
        s.on = p.getInt(k + "on", -1);
        s.kind = p.getString(k + "kind", "");
        s.level = p.getString(k + "level", "");
        s.since = p.getLong(k + "since", 0);
        s.checked = p.getLong(k + "checked", 0);
        s.lastLen = p.getLong(k + "lastLen", 0);
        s.failed = p.getBoolean(k + "failed", false);
        String sp = p.getString(k + "spans", "");
        if (!sp.isEmpty()) {
            try {
                String[] parts = sp.split(",");
                long[] v = new long[parts.length - parts.length % 2];
                for (int i = 0; i < v.length; i++) v[i] = Long.parseLong(parts[i]);
                s.spans = v;
            } catch (NumberFormatException ignored) {
            }
        }
        return s;
    }

    void save(Context c, String regionId) {
        String k = key(regionId);
        StringBuilder sp = new StringBuilder();
        for (long v : spans) { if (sp.length() > 0) sp.append(','); sp.append(v); }
        prefs(c).edit()
                .putInt(k + "on", on).putString(k + "kind", kind).putString(k + "level", level)
                .putLong(k + "since", since).putLong(k + "checked", checked).putLong(k + "lastLen", lastLen)
                .putBoolean(k + "failed", failed).putString(k + "spans", sp.toString())
                .commit();
    }

    /** Drops saved states of places no widget shows any more. */
    static void keepOnly(Context c, Set<String> regionIds) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        boolean changed = false;
        for (String k : p.getAll().keySet()) {
            int u = k.indexOf('_');
            if (k.startsWith("r") && u > 1 && !regionIds.contains(k.substring(1, u))) { e.remove(k); changed = true; }
        }
        if (changed) e.apply();
    }

    private static String key(String regionId) {
        return "r" + regionId + "_";
    }
}
