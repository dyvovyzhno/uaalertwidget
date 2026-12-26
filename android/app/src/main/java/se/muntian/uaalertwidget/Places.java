package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The places the app watches: those added in the app and those shown on widgets. Each one is refreshed, listed
 * in the app with its alerts and has its own notification setting ({@link Notifier#mode}).
 */
final class Places {
    private Places() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("places", Context.MODE_PRIVATE);
    }

    // ---------- the first start ----------

    /**
     * Once, before anything else is saved: is this a new user? Up to 1.6.7 everyone who chose nothing got Kharkiv.
     * Those who have used the app keep it, with their widgets and notifications, and are asked nothing. A new user
     * has no place, and so no notifications and no push topics, until they choose one.
     */
    static synchronized void setUp(Context c) {
        if (prefs(c).contains("choose")) return;
        boolean used = usedBefore(c);
        if (used) Region.keepDefault(c);
        prefs(c).edit().putBoolean("choose", !used).commit();
    }

    /** Every earlier version saved a state for its place in its first refresh, also one that failed. */
    private static boolean usedBefore(Context c) {
        for (String file : new String[]{"alert", "regions", "notify", "places"})
            if (!c.getSharedPreferences(file, Context.MODE_PRIVATE).getAll().isEmpty()) return true;
        return false;
    }

    /** A new user who has not chosen a place yet, in the app or for a widget. */
    static boolean toChoose(Context c) {
        return prefs(c).getBoolean("choose", false);
    }

    static void chosen(Context c) {
        prefs(c).edit().putBoolean("choose", false).commit();
    }

    // ---------- the places ----------

    /**
     * Added in the app, in the order added. Until the list is first changed it is the default place, for those who
     * have one ({@link Region#byDefault}).
     */
    static List<Region> added(Context c) {
        String json = prefs(c).getString("added", null);
        if (json != null) {
            try {
                return parse(json);
            } catch (JSONException ignored) {
            }
        }
        List<Region> l = new ArrayList<>();
        Region def = Region.byDefault(c);
        if (def != null) l.add(def);
        return l;
    }

    static synchronized void add(Context c, Region r) {
        List<Region> l = added(c);
        for (Region x : l) if (x.id.equals(r.id)) return;
        l.add(r);
        save(c, l);
    }

    static synchronized void remove(Context c, String id) {
        List<Region> l = added(c);
        l.removeIf(x -> x.id.equals(id));
        save(c, l);
    }

    private static void save(Context c, List<Region> l) {
        prefs(c).edit().putString("added", format(l)).putBoolean("choose", false).commit();
    }

    /** The place of every widget that has one, one entry per widget. */
    static List<Region> onWidgets(Context c) {
        List<Region> l = new ArrayList<>();
        for (int id : WidgetRenderer.ids(c)) {
            Region r = Region.forWidget(c, id);
            if (r != null) l.add(r);
        }
        return l;
    }

    /**
     * Everything watched, each place once, in the order the app first saw them: a place added later comes last,
     * in the app as in Android's notification settings.
     */
    static List<Region> all(Context c) {
        List<Region> l = merge(added(c), onWidgets(c));
        Map<String, Integer> n = new HashMap<>();
        for (Region r : l) n.put(r.id, number(c, r.id));
        l.sort((a, b) -> Integer.compare(n.get(a.id), n.get(b.id)));
        return l;
    }

    /** A number each place gets when the app first sees it, and keeps, also when it is removed and added again. */
    static synchronized int number(Context c, String regionId) {
        SharedPreferences p = prefs(c);
        int n = p.getInt("n" + regionId, 0);
        if (n == 0) {
            n = p.getInt("n_next", 1);
            p.edit().putInt("n" + regionId, n).putInt("n_next", n + 1).apply();
        }
        return n;
    }

    /** Those added in the app first, in their order, then the ones only on widgets. Pure, for tests. */
    static List<Region> merge(List<Region> added, List<Region> widgets) {
        Map<String, Region> m = new LinkedHashMap<>();
        for (Region r : added) m.put(r.id, r);
        for (Region r : widgets) if (!m.containsKey(r.id)) m.put(r.id, r);
        return new ArrayList<>(m.values());
    }

    static String format(List<Region> l) {
        JSONArray a = new JSONArray();
        for (Region r : l) a.put(r.json());
        return a.toString();
    }

    static List<Region> parse(String json) throws JSONException {
        JSONArray a = new JSONArray(json);
        List<Region> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(Region.fromJson(a.getJSONObject(i)));
        return l;
    }
}
