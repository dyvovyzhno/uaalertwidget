package se.muntian.uaalertwidget;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * siren.pp.ua, a public mirror of the Ukraine Alarm service. Every request the app makes to it is here.
 * The base URL is set per environment in app/build.gradle.
 */
final class SirenApi {
    static final String BASE = BuildConfig.API_BASE_URL;

    private SirenApi() { }

    /** Every active alert in Ukraine: one request serves every widget. See {@link LiveList}. */
    static LiveList active(long maxMs) throws IOException, JSONException {
        Http.Answer a = Http.get(BASE + "alerts", maxMs);
        return LiveList.fromMirror(a.body, a.snapshotAge, System.currentTimeMillis());
    }

    /** Past alerts of a place (its district's and oblast's included) as start,end pairs; end 0 = still on. */
    static List<long[]> history(String regionId) throws IOException, JSONException {
        return parseHistory(new JSONArray(Http.get(BASE + "alerts/regionHistory?regionId=" + regionId)));
    }

    /** The place's English name; the region list has only Ukrainian ones. */
    static String englishName(String regionId) throws IOException, JSONException {
        return new JSONArray(Http.get(BASE + "alerts/" + regionId)).getJSONObject(0).optString("regionEngName", "");
    }

    /** The whole tree of oblasts, districts and communities, as JSON text; the app has its own copy to fall back on. */
    static String regions(long maxMs) throws IOException {
        return Http.get(BASE + "regions", maxMs).body;
    }

    static List<long[]> parseHistory(JSONArray h) throws JSONException {
        List<long[]> out = new ArrayList<>();
        if (h.length() == 0) return out;
        JSONArray alarms = h.getJSONObject(0).optJSONArray("alarms");
        if (alarms == null) return out;
        for (int i = 0; i < alarms.length(); i++) {
            JSONObject a = alarms.getJSONObject(i);
            long st = time(a.optString("startDate"));
            long en = a.optBoolean("isContinue") ? 0 : time(a.optString("endDate"));
            if (st > 0) out.add(new long[]{st, Math.max(en, 0)});
        }
        return out;
    }

    /** API times are UTC, sometimes without the zone; "0001-..." means none. Returns 0 when missing. */
    static long time(String t) {
        if (t == null || t.isEmpty() || t.startsWith("0001")) return 0;
        try {
            if (!t.endsWith("Z") && !t.matches(".*[+-]\\d\\d:\\d\\d$")) t = t + "Z";
            return Instant.parse(t).toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }
}
