package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.junit.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

public class LiveListTest {
    private static final long MIN = AlertState.MIN;
    private static final long NOW = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli();
    private static final String LIST = "[{\"regionId\":\"1293\",\"lastUpdate\":\"2026-12-22T11:50:00Z\",\"activeAlerts\":["
            + "{\"regionId\":\"1293\",\"type\":\"AIR\",\"lastUpdate\":\"2026-12-22T11:50:00Z\",\"activeAlertLevels\":["
            + "{\"alertLevel\":\"Yellow\",\"createdAt\":\"2026-12-22T11:50:00Z\"}]}]}]";

    private static String server(long at) {
        return "{\"at\":" + at + ",\"alerts\":" + LIST + "}";
    }

    private static LiveList aged(long age, boolean mirror) throws Exception {
        return new LiveList(new JSONArray(LIST), System.currentTimeMillis() - age, mirror);
    }

    private static final LiveList.Source DOWN = maxMs -> { throw new IOException("timeout"); };
    private static final LiveList.Source UNUSED = maxMs -> { throw new AssertionError("must not be asked"); };

    private static long soon() {
        return System.currentTimeMillis() + 17_000;
    }

    @Test
    public void theServerIsAskedOnlyWhenTheMirrorDoesNotAnswer() throws Exception {
        LiveList mirror = aged(0, true), server = aged(MIN, false);
        assertSame(mirror, LiveList.fetch(max -> mirror, UNUSED, soon()));
        assertSame(server, LiveList.fetch(DOWN, max -> server, soon()));
        assertNull(LiveList.fetch(DOWN, DOWN, soon()));
    }

    @Test
    public void aMirrorThatStoppedUpdatingGivesWayToTheServer() throws Exception {
        LiveList mirror = aged(20 * MIN, true), server = aged(MIN, false), older = aged(30 * MIN, false);
        assertSame(server, LiveList.fetch(max -> mirror, max -> server, soon()));
        assertSame("still the newest there is, shown with its age", mirror, LiveList.fetch(max -> mirror, DOWN, soon()));
        assertSame(mirror, LiveList.fetch(max -> mirror, max -> older, soon()));
    }

    @Test
    public void aHangingMirrorLeavesTheServerItsTurnAfterAPush() throws Exception {
        long[] given = new long[2];
        LiveList server = aged(0, false);
        LiveList.fetch(max -> { given[0] = max; throw new IOException("timeout"); }, max -> { given[1] = max; return server; }, soon());
        assertTrue("half: " + given[0], given[0] > 8_000 && given[0] <= 8_500);
        assertTrue("the rest: " + given[1], given[1] > 16_000 && given[1] <= 17_000);
        LiveList.fetch(max -> { given[0] = max; throw new IOException("timeout"); }, max -> { given[1] = max; return server; },
                System.currentTimeMillis() - 1_000);
        assertEquals("late already", 6_000, given[0]);
        assertEquals(6_000, given[1]);
    }

    @Test
    public void mirrorsAgeHeader() throws Exception {
        assertEquals(NOW, LiveList.fromMirror(LIST, "1.856", NOW).at);
        assertEquals(NOW, LiveList.fromMirror(LIST, null, NOW).at);
        assertEquals(NOW, LiveList.fromMirror(LIST, "?", NOW).at);
        assertEquals(NOW - 600_000, LiveList.fromMirror(LIST, "600", NOW).at);
    }

    @Test
    public void serversAgeIsToldByItsOwnClock() throws Exception {
        assertEquals(NOW - 40_000, LiveList.fromServer(server(NOW - 40_000), NOW, NOW).at);
        assertFalse(LiveList.fromServer(server(NOW), NOW, NOW).mirror);
        // The phone's clock is an hour ahead, then an hour behind.
        assertEquals(NOW + 60 * MIN - 40_000, LiveList.fromServer(server(NOW - 40_000), NOW, NOW + 60 * MIN).at);
        assertThrows(IOException.class, () -> LiveList.fromServer(server(NOW - 6 * MIN), NOW, NOW - 60 * MIN));
        assertThrows("without the header the phone's clock decides", IOException.class,
                () -> LiveList.fromServer(server(NOW - 6 * MIN), 0, NOW));
    }

    @Test
    public void anEmptyListIsNotAllClear() {
        assertThrows(IOException.class, () -> LiveList.fromMirror("[]", null, NOW));
        assertThrows(IOException.class, () -> LiveList.fromServer("{\"at\":" + NOW + ",\"alerts\":[]}", NOW, NOW));
    }

    @Test
    public void theServersListWorksLikeTheMirrorsWithoutHistory() throws Exception {
        Region city = new Region("1293", "м. Харків", "1293", "");
        LiveList live = LiveList.fromServer(server(NOW - 40_000), NOW, NOW);
        AlertState prev = new AlertState();
        prev.on = 0;
        prev.since = NOW - 100 * MIN;
        prev.lastLen = 20 * MIN;
        prev.spans = new long[]{NOW - 120 * MIN, NOW - 100 * MIN};
        AlertState s = AlertState.compute(city, live.list, null, prev, NOW);
        assertEquals(1, s.on);
        assertEquals("Yellow", s.level);
        assertEquals(NOW - 10 * MIN, s.since);
        assertEquals("the known history stays", 2, s.count24());
        assertEquals("start", Notifier.change(prev, s));
    }

    @Test
    public void aListOlderThanWhatIsShownDoesNotBringAnAlertBack() throws Exception {
        LiveList live = new LiveList(new JSONArray(LIST), NOW - 40_000, false);
        AlertState saved = new AlertState();
        saved.on = 0;
        saved.checked = NOW - 10_000;
        assertTrue(live.olderThan(saved, NOW));
        saved.checked = NOW - 5 * MIN;
        assertFalse(live.olderThan(saved, NOW));
        saved.checked = NOW + 60 * MIN;
        assertFalse("the clock was set back", live.olderThan(saved, NOW));
        assertFalse("nothing shown yet", live.olderThan(new AlertState(), NOW));
    }

    @Test
    public void aPushCountsEvenOverAnOlderList() throws Exception {
        long at = NOW - 5_000;
        Overlay.Entry push = new Overlay.Entry("22", "AIR", "Red:" + at, at, NOW - 2_000);
        Overlay.Result r = Overlay.patch(new JSONArray(LIST), List.of(push), NOW);
        assertTrue(r.changes(new String[]{"1293", "1284", "22"}));
        assertFalse(r.changes(new String[]{"31"}));
    }
}
