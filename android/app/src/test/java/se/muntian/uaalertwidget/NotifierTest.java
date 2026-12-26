package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotifierTest {
    private static AlertState state(int on, String level) {
        AlertState s = new AlertState();
        s.on = on;
        s.level = level;
        return s;
    }

    @Test
    public void startsLevelChangesAndEndsAreTold() {
        assertEquals("start", Notifier.change(state(0, ""), state(1, "Yellow")));
        assertEquals("level", Notifier.change(state(1, "Yellow"), state(1, "Red")));
        assertEquals("end", Notifier.change(state(1, "Red"), state(0, "")));
    }

    @Test
    public void nothingNewIsNotTold() {
        assertNull(Notifier.change(state(1, "Red"), state(1, "Red")));
        assertNull(Notifier.change(state(0, ""), state(0, "")));
        assertNull("a level that disappears is no news", Notifier.change(state(1, "Red"), state(1, "")));
    }

    private static AlertState threat(String kind, String level) {
        AlertState s = state(1, level);
        s.kind = kind;
        return s;
    }

    @Test
    public void anAirAlertIsToldWhileAnotherThreatStaysOn() {
        AlertState artillery = threat("ARTILLERY", ""), red = threat("AIR", "Red");
        assertEquals("start", Notifier.change(artillery, red));
        assertEquals("an air alert without a level", "start", Notifier.change(artillery, threat("AIR", "")));
        assertEquals("air end", Notifier.change(red, artillery));
        assertEquals("level", Notifier.change(threat("AIR", "Yellow"), red));
        assertEquals("end", Notifier.change(red, state(0, "")));
        assertNull("other threats may be listed in any order", Notifier.change(artillery, threat("URBAN_FIGHTS", "")));
    }

    @Test
    public void anotherAlertAfterATimeWithoutDataIsAStart() {
        long now = 1_000 * AlertState.MIN;
        AlertState before = threat("AIR", "Red"), after = threat("AIR", "Red");
        before.checked = now - 60 * AlertState.MIN;
        before.since = now - 70 * AlertState.MIN;
        after.checked = now;
        after.since = now - AlertState.MIN;
        assertEquals("start", Notifier.change(before, after));
        after.since = before.since;
        assertNull("the same one, still on", Notifier.change(before, after));
        before.checked = now - 5 * AlertState.MIN;
        after.since = now - AlertState.MIN;
        assertNull("the data was fresh: only the source's start time moved", Notifier.change(before, after));
    }

    @Test
    public void lessOfAThreat() {
        AlertState red = threat("AIR", "Red"), yellow = threat("AIR", "Yellow"), artillery = threat("ARTILLERY", "");
        assertTrue(Notifier.eases(red, state(0, "")));
        assertTrue(Notifier.eases(red, yellow));
        assertTrue(Notifier.eases(yellow, artillery));
        assertFalse(Notifier.eases(yellow, red));
        assertFalse(Notifier.eases(artillery, yellow));
        assertFalse(Notifier.eases(state(0, ""), yellow));
    }

    @Test
    public void noNotificationWithoutABefore() {
        assertNull("first data after install", Notifier.change(state(-1, ""), state(1, "Red")));
        assertNull(Notifier.change(null, state(1, "Red")));
        AlertState offline = state(1, "Red");
        offline.failed = true;
        assertNull("a failed refresh changes nothing", Notifier.change(state(0, ""), offline));
    }

    @Test
    public void channelsPerPlaceAndMode() {
        assertEquals("p1293_alert", Notifier.channelId("1293", false, true));
        assertEquals("p1293_clear", Notifier.channelId("1293", false, false));
        assertEquals("p1293_alert_quiet", Notifier.channelId("1293", true, true));
        assertEquals("p31_clear_quiet", Notifier.channelId("31", true, false));
        assertTrue("start before end in Android's settings",
                Notifier.channelId("31", true, true).compareTo(Notifier.channelId("31", true, false)) < 0);
    }

    @Test
    public void groupsSortInTheOrderPlacesCame() {
        assertEquals("g001_1293", Notifier.groupId(1, "1293"));
        assertTrue(Notifier.groupId(2, "31").compareTo(Notifier.groupId(10, "1060")) < 0);
        assertTrue("the app's own group comes last", Notifier.groupId(999, "1").compareTo("z_app") < 0);
        assertTrue(Notifier.ourGroup("g012_31"));
        assertFalse(Notifier.ourGroup("z_app"));
    }

    @Test
    public void onlyOwnChannelsAreDeleted() {
        assertTrue(Notifier.ours("p1293_alert_quiet"));
        assertTrue("the shared channels before 1.6", Notifier.ours("alert_off_quiet"));
        assertFalse(Notifier.ours(Updater.CHANNEL));
        assertFalse(Notifier.ours("fcm_fallback_notification_channel"));
        assertFalse(Notifier.ours("p1293_other"));
    }

    @Test
    public void modeBeforeOneIsChosenFollowsTheOldSwitches() {
        assertEquals(Notifier.SOUND, Notifier.defaultMode(true, true));
        assertEquals(Notifier.SILENT, Notifier.defaultMode(true, false));
        assertEquals(Notifier.OFF, Notifier.defaultMode(false, true));
    }
}
