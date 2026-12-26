package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * The last list of active alerts the app got, only the watched places' part of it, with the pushes known then laid
 * over it. When a push comes and no list can be fetched, this says what else is on in the place
 * ({@link Refresher#fromPushes}).
 */
final class KnownList {
    private KnownList() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("known", Context.MODE_PRIVATE);
    }

    static void save(Context c, JSONArray list, long at, Collection<Region> places) {
        Set<String> ids = new HashSet<>();
        for (Region r : places) ids.addAll(Arrays.asList(r.ids()));
        prefs(c).edit().putString("list", only(list, ids).toString()).putLong("at", at).commit();
    }

    /** Null when none was saved. */
    static LiveList load(Context c) {
        String json = prefs(c).getString("list", null);
        if (json == null) return null;
        try {
            return new LiveList(new JSONArray(json), prefs(c).getLong("at", 0), false);
        } catch (JSONException e) {
            return null;
        }
    }

    static JSONArray only(JSONArray list, Set<String> regionIds) {
        JSONArray out = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r != null && regionIds.contains(r.optString("regionId"))) out.put(r);
        }
        return out;
    }
}
