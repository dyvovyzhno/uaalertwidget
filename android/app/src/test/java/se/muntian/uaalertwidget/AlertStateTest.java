package se.muntian.uaalertwidget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AlertStateTest {
    private static final long MIN = AlertState.MIN, H = 60 * MIN;
    private static final long NOW = Instant.parse("2026-12-19T12:00:00Z").toEpochMilli();

    private static final Region CITY = new Region("1293", "м. Харків та Харківська територіальна громада", "1293", "");
    /** A community with its district and oblast above it. */
    private static final Region VILLAGE = new Region("c1", "Агрономічна територіальна громада", "c1,d1,o1", "");

    private static String iso(long ms) {
        return Instant.ofEpochMilli(ms).toString();
    }

    /** One region of the live list, with alerts as type/level/createdAt triples. */
    private static JSONObject region(String id, long lastUpdate, String... alerts) throws Exception {
        JSONArray list = new JSONArray();
        for (int i = 0; i < alerts.length; i += 3) {
            JSONObject a = new JSONObject().put("regionId", id).put("type", alerts[i]).put("lastUpdate", alerts[i + 2]);
            JSONArray levels = new JSONArray();
            if (!alerts[i + 1].isEmpty()) levels.put(new JSONObject().put("alertLevel", alerts[i + 1]).put("createdAt", alerts[i + 2]));
            list.put(a.put("activeAlertLevels", levels));
        }
        return new JSONObject().put("regionId", id).put("lastUpdate", iso(lastUpdate)).put("activeAlerts", list);
    }

    private static JSONArray active(JSONObject... regions) {
        JSONArray a = new JSONArray();
        for (JSONObject r : regions) a.put(r);
        return a;
    }

    private static List<long[]> history(long... pairs) {
        List<long[]> l = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) l.add(new long[]{pairs[i], pairs[i + 1]});
        return l;
    }

    private static AlertState clear(long since, long lastLen, long... spans) {
        AlertState s = new AlertState();
        s.on = 0;
        s.since = since;
        s.lastLen = lastLen;
        s.checked = NOW - 5 * MIN;
        s.spans = spans;
        return s;
    }

    @Test
    public void clearWithoutAnyHistoryFallsBackToTheRegionsLastUpdate() throws Exception {
        AlertState s = AlertState.compute(CITY, active(region("1293", NOW - 3 * H)), history(), null, NOW);
        assertEquals(0, s.on);
        assertEquals(NOW - 3 * H, s.since);
        assertEquals(0, s.count24());
        assertEquals(0, s.lastLen);
    }

    @Test
    public void clearSinceTheEndOfTheLastAlert() throws Exception {
        AlertState s = AlertState.compute(CITY, active(region("1293", 0)),
                history(NOW - 5 * H, NOW - 4 * H, NOW - 2 * H, NOW - 90 * MIN), null, NOW);
        assertEquals(0, s.on);
        assertEquals(NOW - 90 * MIN, s.since);
        assertEquals(30 * MIN, s.lastLen);
        assertArrayEquals(new long[]{NOW - 5 * H, NOW - 4 * H, NOW - 2 * H, NOW - 90 * MIN}, s.spans);
        assertEquals(90 * MIN, s.total24(NOW));
    }

    @Test
    public void ongoingAlertStartsWhereTheHistorySaysItDid() throws Exception {
        AlertState s = AlertState.compute(CITY, active(region("1293", 0, "AIR", "Yellow", iso(NOW - 10 * MIN))),
                history(NOW - 40 * MIN, 0), null, NOW);
        assertEquals(1, s.on);
        assertEquals("AIR", s.kind);
        assertEquals("Yellow", s.level);
        assertEquals(NOW - 40 * MIN, s.since);
        assertArrayEquals(new long[]{NOW - 40 * MIN, 0}, s.spans);
    }

    @Test
    public void anAlertForTheDistrictOrOblastCounts() throws Exception {
        AlertState s = AlertState.compute(VILLAGE, active(region("o1", 0, "AIR", "Red", iso(NOW - 5 * MIN))), history(), null, NOW);
        assertEquals(1, s.on);
        assertEquals("Red", s.level);
        assertEquals(NOW - 5 * MIN, s.since);
    }

    @Test
    public void anAlertElsewhereDoesNot() throws Exception {
        AlertState s = AlertState.compute(VILLAGE, active(region("o2", 0, "AIR", "Red", iso(NOW - 5 * MIN))), history(), null, NOW);
        assertEquals(0, s.on);
    }

    @Test
    public void theAirAlertLeadsAndLevelsCountOnAirAlertsOnly() throws Exception {
        AlertState art = AlertState.compute(CITY, active(region("1293", 0, "ARTILLERY", "Red", iso(NOW - 5 * MIN))), history(), null, NOW);
        assertEquals("ARTILLERY", art.kind);
        assertEquals("", art.level);
        AlertState both = AlertState.compute(CITY, active(region("1293", 0, "ARTILLERY", "Red", iso(NOW - 5 * MIN), "AIR", "", iso(NOW - 2 * MIN))),
                history(), null, NOW);
        assertEquals("AIR", both.kind);
        assertEquals("", both.level);
        assertEquals("the air alert's own start, not the artillery's", NOW - 2 * MIN, both.since);
    }

    @Test
    public void anAirAlertNextToALongThreatKeepsItsStartWhenItsLevelChanges() throws Exception {
        AlertState yellow = AlertState.compute(CITY, active(region("1293", 0, "ARTILLERY", "Red", iso(NOW - 100 * H), "AIR", "Yellow", iso(NOW - 20 * MIN))),
                history(NOW - 100 * H, 0), null, NOW - 5 * MIN);
        assertEquals(NOW - 20 * MIN, yellow.since);
        AlertState red = AlertState.compute(CITY, active(region("1293", 0, "ARTILLERY", "Red", iso(NOW - 100 * H), "AIR", "Red", iso(NOW - MIN))),
                history(NOW - 100 * H, 0), yellow, NOW);
        assertEquals("Red", red.level);
        assertEquals(NOW - 20 * MIN, red.since);
        AlertState over = AlertState.compute(CITY, active(region("1293", 0, "ARTILLERY", "Red", iso(NOW - 100 * H))),
                history(NOW - 100 * H, 0), red, NOW);
        assertEquals("ARTILLERY", over.kind);
        assertEquals(NOW - 100 * H, over.since);
    }

    @Test
    public void dataOlderThanTwelveMinutesIsOldWhetherOrNotTheLastRefreshFailed() {
        AlertState s = clear(NOW - 2 * H, 0);
        s.checked = NOW - 12 * MIN;
        s.failed = true;
        assertTrue(s.stale(NOW));
        assertFalse("one failed refresh does not make the data old", s.old(NOW));
        s.checked = NOW - 13 * MIN;
        assertTrue(s.old(NOW));
        s.failed = false;
        assertTrue(s.old(NOW) && s.stale(NOW));
        assertFalse("no data yet", new AlertState().old(NOW));
    }

    @Test
    public void withoutTheHistoryAnAlertSeenLongAgoIsNotTheOneOnNow() throws Exception {
        AlertState prev = new AlertState();
        prev.on = 1;
        prev.since = NOW - 5 * H;
        prev.checked = NOW - 4 * H;
        prev.spans = new long[]{NOW - 5 * H, 0};
        AlertState s = AlertState.compute(CITY, active(region("1293", 0, "AIR", "Red", iso(NOW - MIN))), null, prev, NOW);
        assertEquals(NOW - MIN, s.since);
        assertArrayEquals(new long[]{NOW - 5 * H, NOW - 4 * H, NOW - MIN, 0}, s.spans);
    }

    @Test
    public void anAlertStillOpenInTheHistoryButOverInTheLiveListEndedJustNow() throws Exception {
        AlertState wasOn = new AlertState();
        wasOn.on = 1;
        wasOn.since = NOW - 60 * MIN;
        wasOn.spans = new long[]{NOW - 60 * MIN, 0};
        AlertState first = AlertState.compute(CITY, active(region("1293", 0)), history(NOW - 3 * H, NOW - 2 * H, NOW - 60 * MIN, 0), wasOn, NOW);
        assertEquals(0, first.on);
        assertEquals(NOW, first.since);
        assertEquals(60 * MIN, first.lastLen);

        // Five minutes on, the history still lags: "clear since" must not move.
        long later = NOW + 5 * MIN;
        AlertState second = AlertState.compute(CITY, active(region("1293", 0)), history(NOW - 3 * H, NOW - 2 * H, NOW - 60 * MIN, 0), first, later);
        assertEquals(NOW, second.since);
        assertEquals(60 * MIN, second.lastLen);
    }

    @Test
    public void aFailedHistoryRequestKeepsWhatWasKnown() throws Exception {
        AlertState prev = clear(NOW - 2 * H, 40 * MIN, NOW - 160 * MIN, NOW - 2 * H);
        AlertState s = AlertState.compute(CITY, active(region("1293", NOW - 10 * H)), null, prev, NOW);
        assertEquals(0, s.on);
        assertEquals(NOW - 2 * H, s.since);
        assertEquals(40 * MIN, s.lastLen);
        assertArrayEquals(new long[]{NOW - 160 * MIN, NOW - 2 * H}, s.spans);
    }

    @Test
    public void aFailedHistoryRequestKeepsTheLastAlertLengthWhenTheDayWasQuiet() throws Exception {
        AlertState prev = clear(NOW - 30 * H, 25 * MIN);
        AlertState s = AlertState.compute(CITY, active(region("1293", NOW - 10 * H)), null, prev, NOW);
        assertEquals(NOW - 30 * H, s.since);
        assertEquals(25 * MIN, s.lastLen);
        assertEquals(0, s.count24());
    }

    @Test
    public void aFailedHistoryRequestStillShowsANewAlert() throws Exception {
        AlertState prev = clear(NOW - 2 * H, 40 * MIN, NOW - 160 * MIN, NOW - 2 * H);
        AlertState s = AlertState.compute(CITY, active(region("1293", 0, "AIR", "Red", iso(NOW - 3 * MIN))), null, prev, NOW);
        assertEquals(1, s.on);
        assertEquals(NOW - 3 * MIN, s.since);
        assertArrayEquals(new long[]{NOW - 160 * MIN, NOW - 2 * H, NOW - 3 * MIN, 0}, s.spans);
    }

    @Test
    public void aFailedHistoryRequestRightAfterAnAlertEnds() throws Exception {
        AlertState prev = new AlertState();
        prev.on = 1;
        prev.since = NOW - 30 * MIN;
        prev.spans = new long[]{NOW - 30 * MIN, 0};
        AlertState s = AlertState.compute(CITY, active(region("1293", 0)), null, prev, NOW);
        assertEquals(0, s.on);
        assertEquals(NOW, s.since);
        assertEquals(30 * MIN, s.lastLen);
    }

    @Test
    public void spansAreCutToTheLast24Hours() throws Exception {
        AlertState s = AlertState.compute(CITY, active(region("1293", 0)), history(NOW - 26 * H, NOW - 23 * H, NOW - 30 * H, NOW - 29 * H), null, NOW);
        assertArrayEquals(new long[]{NOW - 24 * H, NOW - 23 * H}, s.spans);
        assertEquals(NOW - 23 * H, s.since);
    }

    @Test
    public void alertsLessThanAMinuteApartAreOne() throws Exception {
        long t = NOW - 5 * H;
        AlertState s = AlertState.compute(CITY, active(region("1293", 0)), history(t, t + 10 * MIN, t + 10 * MIN + 30_000, t + 20 * MIN), null, NOW);
        assertEquals(1, s.count24());
        assertEquals(20 * MIN, s.lastLen);
    }

    @Test
    public void historyParsing() throws Exception {
        JSONArray h = new JSONArray().put(new JSONObject().put("alarms", new JSONArray()
                .put(new JSONObject().put("startDate", "2026-12-19T10:00:00").put("endDate", "2026-12-19T10:30:00Z").put("isContinue", false))
                .put(new JSONObject().put("startDate", "2026-12-19T11:50:00Z").put("endDate", "0001-01-01T00:00:00").put("isContinue", true))));
        List<long[]> l = SirenApi.parseHistory(h);
        assertEquals(2, l.size());
        assertEquals(Arrays.toString(new long[]{NOW - 2 * H, NOW - 90 * MIN}), Arrays.toString(l.get(0)));
        assertEquals(Arrays.toString(new long[]{NOW - 10 * MIN, 0}), Arrays.toString(l.get(1)));
        assertEquals(0, SirenApi.parseHistory(new JSONArray()).size());
    }

    @Test
    public void times() {
        assertEquals(NOW, SirenApi.time("2026-12-19T12:00:00"));
        assertEquals(NOW, SirenApi.time("2026-12-19T12:00:00Z"));
        assertEquals(NOW, SirenApi.time("2026-12-19T14:00:00+02:00"));
        assertEquals(0, SirenApi.time("0001-01-01T00:00:00"));
        assertEquals(0, SirenApi.time("garbage"));
        assertEquals(0, SirenApi.time(null));
    }
}
