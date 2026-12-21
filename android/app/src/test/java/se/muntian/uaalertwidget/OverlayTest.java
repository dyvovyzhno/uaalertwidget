package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class OverlayTest {
    private static final long MIN = AlertState.MIN;
    private static final long NOW = Instant.parse("2026-12-21T12:00:00Z").toEpochMilli();
    private static final Region CITY = new Region("1293", "м. Харків", "1293,1284,22", "");

    private static String iso(long ms) {
        return Instant.ofEpochMilli(ms).toString();
    }

    /** An alert of the live list: region, type, level ("" for none), start. */
    private static JSONObject alert(String region, String type, String level, long start) throws Exception {
        JSONArray levels = new JSONArray();
        if (!level.isEmpty()) levels.put(new JSONObject().put("alertLevel", level).put("reason", "").put("createdAt", iso(start)));
        return new JSONObject().put("regionId", region).put("type", type).put("lastUpdate", iso(start)).put("activeAlertLevels", levels);
    }

    private static JSONObject entry(String region, JSONObject... alerts) throws Exception {
        JSONArray al = new JSONArray();
        for (JSONObject a : alerts) al.put(a);
        return new JSONObject().put("regionId", region).put("lastUpdate", iso(NOW - 60 * MIN)).put("activeAlerts", al);
    }

    private static JSONArray list(JSONObject... entries) {
        JSONArray a = new JSONArray();
        for (JSONObject e : entries) a.put(e);
        return a;
    }

    private static Overlay.Entry push(String region, String type, String lv, long at) {
        Map<String, String> d = new HashMap<>();
        d.put("src", "hook");
        d.put("r", region);
        d.put("type", type);
        d.put("lv", lv);
        d.put("at", String.valueOf(at));
        return Overlay.parse(d, at + 5_000);
    }

    private static AlertState state(JSONArray active) throws Exception {
        return AlertState.compute(CITY, active, Collections.emptyList(), null, NOW);
    }

    @Test
    public void parsesOnlyWebhookPushes() {
        Map<String, String> d = new HashMap<>();
        d.put("r", "1293");
        d.put("on", "1");
        d.put("sig", "AIR:Red");
        assertNull("the minute check's push says nothing to lay over", Overlay.parse(d, NOW));
        Overlay.Entry e = push("1293", "AIR", "Red:" + (NOW - MIN), NOW - MIN);
        assertEquals("1293|AIR", e.key());
        assertEquals("[Red]", e.levels().toString());
        d.put("src", "hook");
        d.put("type", "AIR");
        d.put("lv", "");
        d.put("at", "x");
        assertNull("a bad time", Overlay.parse(d, NOW));
    }

    @Test
    public void startShowsBeforeTheMirrorHasIt() throws Exception {
        long start = NOW - 30_000;
        JSONArray mirror = list(entry("100", alert("100", "AIR", "Red", NOW - 60 * MIN)));
        Overlay.Result r = Overlay.patch(mirror, List.of(push("1293", "AIR", "Yellow:" + start, start)), NOW);
        assertEquals(1, r.kept.size());
        AlertState s = state(r.list);
        assertEquals(1, s.on);
        assertEquals("AIR", s.kind);
        assertEquals("Yellow", s.level);
        assertEquals(start, s.since);
        assertEquals("the mirror's list is not changed", 1, mirror.length());
    }

    @Test
    public void levelChangeAndEndReplaceTheMirrorsAlertEverywhereItIsListed() throws Exception {
        long start = NOW - 20 * MIN;
        // The oblast's alert, listed under the oblast and again under the city's own entry.
        JSONArray mirror = list(entry("22", alert("22", "AIR", "Yellow", start)), entry("1293", alert("22", "AIR", "Yellow", start)));

        Overlay.Result red = Overlay.patch(mirror, List.of(push("22", "AIR", "Red:" + (NOW - MIN), NOW - MIN)), NOW);
        assertEquals("Red", state(red.list).level);

        Overlay.Result end = Overlay.patch(mirror, List.of(push("22", "AIR", "", NOW - MIN)), NOW);
        assertEquals(0, state(end.list).on);
        assertEquals(1, end.kept.size());
    }

    @Test
    public void droppedOnceTheMirrorAgreesOrHasSomethingNewer() throws Exception {
        long start = NOW - 2 * MIN;
        JSONArray agrees = list(entry("1293", alert("1293", "AIR", "Yellow", start)));
        assertTrue(Overlay.patch(agrees, List.of(push("1293", "AIR", "Yellow:" + start, start)), NOW).kept.isEmpty());

        JSONArray newer = list(entry("1293", alert("1293", "AIR", "Red", NOW - MIN)));
        Overlay.Result r = Overlay.patch(newer, List.of(push("1293", "AIR", "Yellow:" + start, start)), NOW);
        assertTrue(r.kept.isEmpty());
        assertEquals("the mirror wins", "Red", state(r.list).level);

        JSONArray over = list(entry("100", alert("100", "AIR", "Red", start)));
        assertTrue("an end the mirror shows too", Overlay.patch(over, List.of(push("1293", "AIR", "", start)), NOW).kept.isEmpty());
    }

    @Test
    public void expiresSoAWrongPushCannotStick() throws Exception {
        JSONArray mirror = list(entry("100", alert("100", "AIR", "Red", NOW - 60 * MIN)));
        Overlay.Entry old = push("1293", "AIR", "Red:" + (NOW - 11 * MIN), NOW - 11 * MIN);
        Overlay.Result r = Overlay.patch(mirror, List.of(old), NOW);
        assertTrue(r.kept.isEmpty());
        assertEquals(0, state(r.list).on);
    }

    @Test
    public void otherTypesInTheRegionStay() throws Exception {
        long start = NOW - 30 * MIN;
        JSONArray mirror = list(entry("1293", alert("1293", "ARTILLERY", "Red", start), alert("1293", "AIR", "Yellow", start)));
        Overlay.Result r = Overlay.patch(mirror, List.of(push("1293", "AIR", "", NOW - MIN)), NOW);
        AlertState s = state(r.list);
        assertEquals(1, s.on);
        assertEquals("ARTILLERY", s.kind);
    }
}
