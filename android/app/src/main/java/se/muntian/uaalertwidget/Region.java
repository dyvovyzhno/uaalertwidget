package se.muntian.uaalertwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** A place to watch: its own id, the ids above it (district, oblast) and names. */
final class Region {
    final String id;
    final String name;      // full official name
    final String chain;     // comma separated: id, then parents
    final String parents;   // "Харківський район, Харківська область" or ""

    /** The place of everyone who chose none, up to 1.6.7. */
    static final Region KHARKIV = new Region("1293", "м. Харків та Харківська територіальна громада", "1293", "");

    Region(String id, String name, String chain, String parents) {
        this.id = id;
        this.name = name;
        this.chain = chain;
        this.parents = parents;
    }

    String[] ids() {
        return chain.split(",");
    }

    /** Short label for the widget header, in English when the phone is not in Ukrainian and we know the name. */
    String shortName(Context c) {
        String lang = c.getResources().getConfiguration().getLocales().get(0).getLanguage();
        if (!"uk".equals(lang)) {
            String en = englishName(c, id);
            if (en != null && !en.isEmpty()) return englishShort(en);
        }
        return shortName();
    }

    /** "Kharkiv city and Kharkiv territorial community" → "Kharkiv city"; "X territorial community" → "X community". */
    static String englishShort(String en) {
        int t = en.indexOf(" and ");
        if (t > 0) return en.substring(0, t);
        return en.replace(" territorial community", " community");
    }

    /** Short Ukrainian label. */
    String shortName() {
        String n = name;
        if (n.startsWith("м. ")) {
            n = n.substring(3);
            int t = n.indexOf(" та ");
            if (t > 0) n = n.substring(0, t);
            return n;
        }
        if (n.startsWith("смт ") || n.startsWith("с. ")) {
            int t = n.indexOf(" та ");
            if (t > 0) n = n.substring(0, t);
            return n;
        }
        return n.replace(" територіальна громада", " громада");
    }

    JSONObject json() {
        try {
            return new JSONObject().put("id", id).put("name", name).put("chain", chain).put("parents", parents);
        } catch (JSONException e) {
            throw new IllegalStateException(e);  // only for a non-finite number, and there are none
        }
    }

    static Region fromJson(JSONObject o) throws JSONException {
        String id = o.getString("id");
        return new Region(id, o.optString("name"), o.optString("chain", id), o.optString("parents"));
    }

    // ---------- storage ----------

    /** English names come from the alerts endpoint (the region list has none); cached by id. */
    static String englishName(Context c, String id) {
        return prefs(c).getString("en_" + id, null);
    }

    static void setEnglishName(Context c, String id, String name) {
        prefs(c).edit().putString("en_" + id, name).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("regions", Context.MODE_PRIVATE);
    }

    private static Region read(SharedPreferences p, String key) {
        String id = p.getString(key + "id", null);
        if (id == null) return null;
        return new Region(id, p.getString(key + "name", ""), p.getString(key + "chain", id), p.getString(key + "parents", ""));
    }

    private void write(SharedPreferences.Editor e, String key) {
        e.putString(key + "id", id).putString(key + "name", name).putString(key + "chain", chain).putString(key + "parents", parents);
    }

    /**
     * The place of a widget that has none of its own, or null. Only those who used the app up to 1.6.7 have it: it was
     * Kharkiv, or what the app screen set before 1.6, and stays that. New users have none, so no place is guessed.
     */
    static Region byDefault(Context c) {
        return read(prefs(c), "def_");
    }

    /** Writes down the default that up to 1.6.7 went without saying ({@link Places#setUp}). */
    static void keepDefault(Context c) {
        if (byDefault(c) != null) return;
        SharedPreferences.Editor e = prefs(c).edit();
        KHARKIV.write(e, "def_");
        e.commit();
    }

    /** Null when no place was chosen for the widget: it then asks for one. */
    static Region forWidget(Context c, int widgetId) {
        Region r = read(prefs(c), "w" + widgetId + "_");
        return r != null ? r : byDefault(c);
    }

    static void setForWidget(Context c, int widgetId, Region r) {
        SharedPreferences.Editor e = prefs(c).edit();
        r.write(e, "w" + widgetId + "_");
        e.commit();
    }

    static void forget(Context c, int widgetId) {
        String k = "w" + widgetId + "_";
        prefs(c).edit().remove(k + "id").remove(k + "name").remove(k + "chain").remove(k + "parents").apply();
    }
}
