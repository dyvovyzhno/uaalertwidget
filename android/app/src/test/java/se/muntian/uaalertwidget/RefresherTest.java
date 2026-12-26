package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.Instant;
import java.util.List;

/** What the pushes alone say about a place, when no list of alerts can be fetched. */
public class RefresherTest {
    private static final long MIN = AlertState.MIN;
    private static final long NOW = Instant.parse("2026-12-26T12:00:00Z").toEpochMilli();
    private static final Region VILLAGE = new Region("1284", "Липецька територіальна громада", "1284,125,22", "");

    private static JSONObject entry(String region, String type, String level, long start) throws Exception {
        String t = Instant.ofEpochMilli(start).toString();
        return new JSONObject().put("regionId", region).put("lastUpdate", t).put("activeAlerts", new JSONArray().put(
                new JSONObject().put("regionId", region).put("type", type).put("lastUpdate", t).put("activeAlertLevels",
                        new JSONArray().put(new JSONObject().put("alertLevel", level).put("createdAt", t)))));
    }

    /** The last list fetched, this long ago. */
    private static LiveList known(long age, JSONObject... entries) {
        JSONArray a = new JSONArray();
        for (JSONObject e : entries) a.put(e);
        return new LiveList(a, NOW - age, false);
    }

    private static Overlay.Entry push(String region, String type, String lv) {
        return new Overlay.Entry(region, type, lv, NOW - 3_000, NOW);
    }

    private static String start(String level) {
        return level + ":" + (NOW - 3_000);
    }

    private static AlertState saved(int on, String kind, String level, long age) {
        AlertState s = new AlertState();
        s.on = on;
        s.kind = kind;
        s.level = level;
        s.checked = NOW - age;
        s.since = NOW - age - 30 * MIN;
        if (on == 1) s.spans = new long[]{s.since, 0};
        return s;
    }

    @Test
    public void aStartIsToldWhateverTheAgeOfTheList() throws Exception {
        for (LiveList list : new LiveList[]{known(3 * MIN), known(60 * MIN), null}) {
            AlertState prev = saved(0, "", "", 3 * MIN);
            AlertState s = Refresher.fromPushes(VILLAGE, prev, list, List.of(push("22", "AIR", start("Red"))), NOW);
            assertEquals("start", Notifier.change(prev, s));
            assertEquals("Red", s.level);
            assertEquals(NOW - 3_000, s.since);
            assertEquals(NOW, s.checked);
        }
    }

    @Test
    public void anEndIsToldOnlyOverARecentList() throws Exception {
        AlertState prev = saved(1, "AIR", "Red", 3 * MIN);
        List<Overlay.Entry> end = List.of(push("1284", "AIR", ""));
        AlertState s = Refresher.fromPushes(VILLAGE, prev, known(3 * MIN, entry("1284", "AIR", "Red", NOW - 33 * MIN)), end, NOW);
        assertEquals("end", Notifier.change(prev, s));
        assertNull("the oblast may have gone on alert since", Refresher.fromPushes(VILLAGE, prev, known(11 * MIN), end, NOW));
        assertNull(Refresher.fromPushes(VILLAGE, prev, null, end, NOW));
    }

    @Test
    public void anEndIsToldAlsoWhenTheAlertCameByPushAfterTheList() throws Exception {
        // The start's push has been replaced by the end's, so the list and the push agree: clear.
        AlertState prev = saved(1, "AIR", "Red", MIN);
        AlertState s = Refresher.fromPushes(VILLAGE, prev, known(3 * MIN), List.of(push("1284", "AIR", "")), NOW);
        assertEquals("end", Notifier.change(prev, s));
    }

    @Test
    public void theOblastsAlertStaysWhenTheCommunitysEnds() throws Exception {
        AlertState prev = saved(1, "AIR", "Red", 3 * MIN);
        AlertState s = Refresher.fromPushes(VILLAGE, prev, known(3 * MIN, entry("1284", "AIR", "Red", NOW - 33 * MIN), entry("22", "AIR", "Red", NOW - 10 * MIN)),
                List.of(push("1284", "AIR", "")), NOW);
        assertEquals(1, s.on);
        assertNull(Notifier.change(prev, s));
    }

    @Test
    public void anAirAlertEndsNextToArtilleryOnlyOverARecentList() throws Exception {
        AlertState prev = saved(1, "AIR", "Yellow", 3 * MIN);
        JSONObject artillery = entry("1284", "ARTILLERY", "Red", NOW - 900 * MIN);
        List<Overlay.Entry> end = List.of(push("1284", "AIR", ""));
        assertEquals("air end", Notifier.change(prev, Refresher.fromPushes(VILLAGE, prev, known(3 * MIN, artillery), end, NOW)));
        // An old list is not used, so another threat's push must not read as the end of the air alert.
        assertNull(Refresher.fromPushes(VILLAGE, prev, known(60 * MIN), List.of(push("1284", "ARTILLERY", start("Red"))), NOW));
        assertNull("nor may the level go down", Refresher.fromPushes(VILLAGE, saved(1, "AIR", "Red", 3 * MIN), null, List.of(push("1284", "AIR", start("Yellow"))), NOW));
    }

    @Test
    public void aPushCountsOnce() throws Exception {
        List<Overlay.Entry> pushes = List.of(push("22", "AIR", start("Red")));
        AlertState s = Refresher.fromPushes(VILLAGE, saved(0, "", "", 3 * MIN), null, pushes, NOW);
        assertNotNull(s);
        assertNull("already in the state", Refresher.fromPushes(VILLAGE, s, null, pushes, NOW + MIN));
        assertNull("another place", Refresher.fromPushes(new Region("31", "м. Київ", "31", ""), saved(0, "", "", 3 * MIN), null, pushes, NOW));
        assertNull("expired", Refresher.fromPushes(VILLAGE, saved(0, "", "", 30 * MIN), null, pushes, NOW + 11 * MIN));
    }
}
