package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Alert state for one place from siren.pp.ua, a public mirror of the Ukraine Alarm service.
 * A place is on alert when it, its district or its oblast has an active alert.
 */
final class AlertState {
    /** Data source; set per environment in app/build.gradle. */
    static final String API = BuildConfig.API_BASE_URL;
    static final long MIN = 60_000L, DAY = 86_400_000L;
    /** Data older than this is shown as "data as of". */
    static final long STALE = 12 * MIN;

    /** -1 no data yet, 0 clear, 1 alert. */
    int on = -1;
    String kind = "";
    String level = "";
    long since;
    long checked;
    long lastLen;
    boolean failed;
    /** Alert spans in the last 24 h, oldest first, as start,end pairs (end 0 = still on). */
    long[] spans = new long[0];

    // ---------- storage ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("alert", Context.MODE_PRIVATE);
    }

    static AlertState load(Context c, String regionId) {
        SharedPreferences p = prefs(c);
        String k = "r" + regionId + "_";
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
            String[] parts = sp.split(",");
            s.spans = new long[parts.length];
            for (int i = 0; i < parts.length; i++) s.spans[i] = Long.parseLong(parts[i]);
        }
        return s;
    }

    void save(Context c, String regionId) {
        String k = "r" + regionId + "_";
        StringBuilder sp = new StringBuilder();
        for (long v : spans) { if (sp.length() > 0) sp.append(','); sp.append(v); }
        prefs(c).edit()
                .putInt(k + "on", on).putString(k + "kind", kind).putString(k + "level", level)
                .putLong(k + "since", since).putLong(k + "checked", checked).putLong(k + "lastLen", lastLen)
                .putBoolean(k + "failed", failed).putString(k + "spans", sp.toString())
                .commit();
    }

    // ---------- network ----------

    static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(8000);
        con.setReadTimeout(10000);
        con.setRequestProperty("Accept", "application/json");
        try {
            int code = con.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            con.disconnect();
        }
    }

    static long parse(String t) {
        if (t == null || t.isEmpty() || t.startsWith("0001")) return 0;
        try {
            if (!t.endsWith("Z") && !t.matches(".*[+-]\\d\\d:\\d\\d$")) t = t + "Z";
            return Instant.parse(t).toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    /** All active alerts in Ukraine, one request for every widget. */
    static JSONArray fetchActive() throws Exception {
        return new JSONArray(get(API + "alerts"));
    }

    /** State for a region from the active list, plus its history (best effort). */
    static AlertState compute(Region region, JSONArray active) throws Exception {
        long now = System.currentTimeMillis();
        Set<String> chain = new HashSet<>(Arrays.asList(region.ids()));
        AlertState s = new AlertState();
        s.checked = now;

        List<JSONObject> mine = new ArrayList<>();
        for (int i = 0; i < active.length(); i++) {
            JSONObject r = active.getJSONObject(i);
            if (!chain.contains(r.optString("regionId"))) continue;
            JSONArray al = r.optJSONArray("activeAlerts");
            if (al != null) for (int j = 0; j < al.length(); j++) mine.add(al.getJSONObject(j));
        }
        s.on = mine.isEmpty() ? 0 : 1;

        JSONObject main = null;
        boolean red = false, yellow = false;
        long start = Long.MAX_VALUE;
        for (JSONObject a : mine) {
            boolean air = "AIR".equals(a.optString("type"));
            if (air && (main == null || !"AIR".equals(main.optString("type")))) main = a;
            if (main == null) main = a;
            JSONArray lv = a.optJSONArray("activeAlertLevels");
            if (lv != null) for (int j = 0; j < lv.length(); j++) {
                JSONObject l = lv.getJSONObject(j);
                if (air && "Red".equals(l.optString("alertLevel"))) red = true;
                if (air && "Yellow".equals(l.optString("alertLevel"))) yellow = true;
                long t = parse(l.optString("createdAt"));
                if (t > 0) start = Math.min(start, t);
            }
            if (lv == null || lv.length() == 0) {
                long t = parse(a.optString("lastUpdate"));
                if (t > 0) start = Math.min(start, t);
            }
        }
        s.kind = main != null ? main.optString("type", "") : "";
        s.level = red ? "Red" : yellow ? "Yellow" : "";

        // History of a community already holds the alerts of its district and oblast.
        List<long[]> past = new ArrayList<>();
        try {
            JSONArray h = new JSONArray(get(API + "alerts/regionHistory?regionId=" + region.id));
            JSONArray alarms = h.getJSONObject(0).getJSONArray("alarms");
            for (int i = 0; i < alarms.length(); i++) {
                JSONObject a = alarms.getJSONObject(i);
                long st = parse(a.optString("startDate"));
                long en = a.optBoolean("isContinue") ? 0 : parse(a.optString("endDate"));
                if (st > 0) past.add(new long[]{st, en > 0 ? en : 0});
            }
        } catch (Exception ignored) {
        }

        // Join everything that overlaps or touches into spans, oldest first.
        List<long[]> all = new ArrayList<>();
        if (s.on == 1 && start != Long.MAX_VALUE) all.add(new long[]{start, now});
        for (long[] p : past) {
            if (p[1] == 0 && s.on == 0) continue;  // history says ongoing, live list says no: trust live
            all.add(new long[]{p[0], p[1] > 0 ? p[1] : now});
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
        } else {
            long ended = 0;
            for (long[] p : merged) ended = Math.max(ended, p[1]);
            s.since = ended;
            if (s.since == 0) {
                for (int i = 0; i < active.length(); i++) {
                    JSONObject r = active.getJSONObject(i);
                    if (region.id.equals(r.optString("regionId"))) s.since = parse(r.optString("lastUpdate"));
                }
            }
        }
        for (int i = merged.size() - 1; i >= 0; i--) {
            long[] p = merged.get(i);
            if (p[1] < now - MIN || s.on == 0) { s.lastLen = p[1] - p[0]; break; }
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

    // ---------- text ----------

    boolean stale() {
        return failed || (checked > 0 && System.currentTimeMillis() - checked > STALE);
    }

    String title(Context c) {
        if (on < 0) return c.getString(R.string.title_no_data);
        if (on == 1) return c.getString("AIR".equals(kind) || kind.isEmpty() ? R.string.title_air : R.string.title_alert);
        return c.getString(R.string.title_clear);
    }

    String sinceLine(Context c) {
        if (on < 0) return c.getString(failed ? R.string.offline_tap : R.string.tap_to_refresh);
        if (stale()) return (failed ? c.getString(R.string.offline_prefix) : "") + c.getString(R.string.data_as_of, when(c, checked));
        if (since <= 0) return on == 1 ? c.getString(R.string.on_now) : "";
        return c.getString(on == 1 ? R.string.since_alert : R.string.since_clear, when(c, since));
    }

    /** Shorter form for the one-line widget, where the place name is the title. */
    String sinceShort(Context c) {
        if (on < 0 || stale() || since <= 0) {
            if (on >= 0 && !stale()) return title(c);
            return sinceLine(c);
        }
        return c.getString(on == 1 ? R.string.short_alert : R.string.short_clear, when(c, since));
    }

    /** Level when on alert; how long the last one lasted when clear. */
    String second(Context c) {
        if (on == 1) {
            if ("AIR".equals(kind)) {
                if ("Red".equals(level)) return c.getString(R.string.level_red);
                if ("Yellow".equals(level)) return c.getString(R.string.level_yellow);
                return "";
            }
            switch (kind) {
                case "ARTILLERY": return c.getString(R.string.kind_artillery);
                case "URBAN_FIGHTS": return c.getString(R.string.kind_urban);
                case "CHEMICAL": return c.getString(R.string.kind_chemical);
                case "NUCLEAR": return c.getString(R.string.kind_nuclear);
                default: return "";
            }
        }
        if (on == 0 && lastLen > 0) return c.getString(R.string.last_lasted, span(c, lastLen));
        return "";
    }

    int count24() {
        return spans.length / 2;
    }

    long total24() {
        long now = System.currentTimeMillis(), t = 0;
        for (int i = 0; i + 1 < spans.length; i += 2) t += (spans[i + 1] == 0 ? now : spans[i + 1]) - spans[i];
        return t;
    }

    String dayLine(Context c, boolean full) {
        if (on < 0) return c.getString(R.string.day_head);
        int n = count24();
        if (n == 0) return c.getString(R.string.day_none);
        String count = c.getResources().getQuantityString(R.plurals.alerts, n, n);
        return c.getString(R.string.day_count, count + (full ? " · " + span(c, total24()) : ""));
    }

    static String when(Context c, long ms) {
        ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        String hm = DateTimeFormatter.ofPattern("HH:mm").format(t);
        if (t.toLocalDate().equals(today)) return hm;
        if (t.toLocalDate().equals(today.minusDays(1))) return c.getString(R.string.yesterday, hm);
        return DateTimeFormatter.ofPattern("dd.MM").format(t) + " " + hm;
    }

    static String span(Context c, long ms) {
        long m = Math.max(1, Math.round(ms / (double) MIN));
        if (m < 60) return c.getString(R.string.minutes, (int) m);
        String h = c.getString(R.string.hours, (int) (m / 60));
        return m % 60 != 0 ? h + " " + c.getString(R.string.minutes, (int) (m % 60)) : h;
    }
}
