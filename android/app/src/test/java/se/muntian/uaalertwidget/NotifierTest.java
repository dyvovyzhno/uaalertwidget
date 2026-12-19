package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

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

    @Test
    public void noNotificationWithoutABefore() {
        assertNull("first data after install", Notifier.change(state(-1, ""), state(1, "Red")));
        assertNull(Notifier.change(null, state(1, "Red")));
        AlertState offline = state(1, "Red");
        offline.failed = true;
        assertNull("a failed refresh changes nothing", Notifier.change(state(0, ""), offline));
    }
}
