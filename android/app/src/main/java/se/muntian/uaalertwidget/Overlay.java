package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * What a webhook push said about one region's alert of one type, laid over the live list until siren.pp.ua says
 * the same. The server pushes Ukraine Alarm's webhooks seconds after an alert starts, changes or ends; the mirror
 * shows it a little later. Without this, the refresh a push starts would still read the old state and the
 * notification would wait for the next push. A push is dropped from here once the mirror agrees, once the mirror
 * has something newer, or after {@link #TTL}, so a lost or wrong push cannot stick. The app's own server's list
 * ({@link LiveList}) is up to a minute behind the pushes too, and is treated the same.
 */
final class Overlay {
    static final long TTL = 10 * AlertState.MIN;

    /** One push: region, alert type, the levels on with their starts ("Red:ms,Yellow:ms", "" when over). */
    static final class Entry {
        final String region, type, lv;
        /** When the change happened (server's time) and when the phone got it (phone's time). */
        final long at, got;

        Entry(String region, String type, String lv, long at, long got) {
            this.region = region;
            this.type = type;
            this.lv = lv;
            this.at = at;
            this.got = got;
        }

        String key() {
            return region + "|" + type;
        }

        TreeSet<String> levels() {
            TreeSet<String> s = new TreeSet<>();
            if (!lv.isEmpty()) for (String part : lv.split(",")) s.add(part.split(":", 2)[0]);
            return s;
        }
    }

    /** The list with the pushes laid over it, and the pushes still needed (the rest can go). */
    static final class Result {
        final JSONArray list;
        final List<Entry> kept = new ArrayList<>();
        /** Every push not expired, also those the list already agrees with. */
        private final List<Entry> heard = new ArrayList<>();

        Result(JSONArray list) {
            this.list = list;
        }

        /** Whether one of the pushes laid over the list is about one of these regions. */
        boolean changes(String[] regionIds) {
            for (Entry e : kept) for (String id : regionIds) if (e.region.equals(id)) return true;
            return false;
        }

        /** When the phone got the newest push about one of these regions, 0 when there is none. */
        long newest(String[] regionIds) {
            long got = 0;
            for (Entry e : heard) for (String id : regionIds) if (e.region.equals(id)) got = Math.max(got, e.got);
            return got;
        }
    }

    private Overlay() { }

    // ---------- the pure part ----------

    /** A push's data as an entry, or null when it is not a webhook push. */
    static Entry parse(Map<String, String> data, long got) {
        if (!"hook".equals(data.get("src"))) return null;
        String r = data.get("r"), type = data.get("type"), lv = data.get("lv");
        if (r == null || !r.matches("\\d+") || type == null || !type.matches("[A-Z_]+") || lv == null) return null;
        long at;
        try {
            at = Long.parseLong(data.get("at"));
        } catch (Exception e) {
            return null;
        }
        return new Entry(r, type, lv, at, got);
    }

    /** Lays the entries over the live list. Does not change active. */
    static Result patch(JSONArray active, List<Entry> entries, long now) throws JSONException {
        Result out = new Result(new JSONArray(active.toString()));
        for (Entry e : entries) {
            if (now - e.got > TTL || now < e.got) continue;
            out.heard.add(e);
            // What the mirror has for this region and type, and how new it is.
            TreeSet<String> mirror = new TreeSet<>();
            long newest = 0;
            for (int i = 0; i < out.list.length(); i++) {
                JSONArray al = out.list.getJSONObject(i).optJSONArray("activeAlerts");
                if (al == null) continue;
                for (int j = 0; j < al.length(); j++) {
                    JSONObject a = al.getJSONObject(j);
                    if (!e.region.equals(a.optString("regionId")) || !e.type.equals(a.optString("type"))) continue;
                    newest = Math.max(newest, SirenApi.time(a.optString("lastUpdate")));
                    JSONArray lv = a.optJSONArray("activeAlertLevels");
                    if (lv == null || lv.length() == 0) mirror.add("-");
                    else for (int k = 0; k < lv.length(); k++) {
                        JSONObject l = lv.getJSONObject(k);
                        mirror.add(l.optString("alertLevel", "-").isEmpty() ? "-" : l.optString("alertLevel"));
                        newest = Math.max(newest, SirenApi.time(l.optString("createdAt")));
                    }
                }
            }
            if (mirror.equals(e.levels()) || newest > e.at) continue;  // the mirror has caught up, or moved on
            out.kept.add(e);

            // Take the mirror's alerts of this type in this region out of every entry (an entry lists its
            // district's and oblast's alerts too), then put the push's in the region's own entry.
            JSONObject own = null;
            for (int i = 0; i < out.list.length(); i++) {
                JSONObject r = out.list.getJSONObject(i);
                if (e.region.equals(r.optString("regionId"))) own = r;
                JSONArray al = r.optJSONArray("activeAlerts");
                if (al == null) continue;
                JSONArray left = new JSONArray();
                for (int j = 0; j < al.length(); j++) {
                    JSONObject a = al.getJSONObject(j);
                    if (!(e.region.equals(a.optString("regionId")) && e.type.equals(a.optString("type")))) left.put(a);
                }
                r.put("activeAlerts", left);
            }
            if (e.lv.isEmpty()) continue;
            if (own == null) {
                own = new JSONObject().put("regionId", e.region).put("lastUpdate", iso(e.at)).put("activeAlerts", new JSONArray());
                out.list.put(own);
            }
            JSONArray levels = new JSONArray();
            for (String part : e.lv.split(",")) {
                String[] p = part.split(":", 2);
                long start = 0;
                try {
                    start = p.length > 1 ? Long.parseLong(p[1]) : 0;
                } catch (NumberFormatException ignored) {
                }
                JSONObject l = new JSONObject().put("reason", "").put("createdAt", iso(start > 0 ? start : e.at));
                if (!"-".equals(p[0])) l.put("alertLevel", p[0]);
                levels.put(l);
            }
            JSONArray al = own.optJSONArray("activeAlerts");
            if (al == null) own.put("activeAlerts", al = new JSONArray());
            al.put(new JSONObject().put("regionId", e.region).put("type", e.type).put("lastUpdate", iso(e.at))
                    .put("activeAlertLevels", levels));
        }
        return out;
    }

    private static String iso(long ms) {
        return Instant.ofEpochMilli(ms).toString();
    }

    // ---------- storage ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("overlay", Context.MODE_PRIVATE);
    }

    /**
     * Keeps a webhook push and returns it; null when it is not one, or older than a push for the same region and type
     * already kept.
     */
    static synchronized Entry put(Context c, Map<String, String> data, long now) {
        Entry e = parse(data, now);
        if (e == null) return null;
        Entry old = decode(e.key(), prefs(c).getString(e.key(), null));
        if (old != null && old.at > e.at) return null;
        prefs(c).edit().putString(e.key(), e.at + ";" + e.got + ";" + e.lv).commit();
        return e;
    }

    /** The pushes kept now. */
    static synchronized List<Entry> kept(Context c) {
        List<Entry> entries = new ArrayList<>();
        for (Map.Entry<String, ?> kv : prefs(c).getAll().entrySet()) {
            Entry e = decode(kv.getKey(), String.valueOf(kv.getValue()));
            if (e != null) entries.add(e);
        }
        return entries;
    }

    /** The live list with the kept pushes laid over it; forgets the ones no longer needed. */
    static synchronized Result apply(Context c, JSONArray active, long now) throws JSONException {
        List<Entry> entries = kept(c);
        if (entries.isEmpty()) return new Result(active);
        Result r = patch(active, entries, now);
        SharedPreferences.Editor ed = prefs(c).edit().clear();
        for (Entry e : r.kept) ed.putString(e.key(), e.at + ";" + e.got + ";" + e.lv);
        ed.commit();
        return r;
    }

    private static Entry decode(String key, String value) {
        if (value == null) return null;
        String[] k = key.split("\\|", 2), v = value.split(";", 3);
        if (k.length < 2 || v.length < 3) return null;
        try {
            return new Entry(k[0], k[1], v[2], Long.parseLong(v[0]), Long.parseLong(v[1]));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
