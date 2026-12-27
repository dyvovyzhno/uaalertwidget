package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What the Quick Settings tile shows for a state: old data must never look like all clear, nor like an alert. */
public class AlertTileTest {
    private static final long NOW = 1_766_800_000_000L;

    private static AlertState state(int on, long age) {
        AlertState s = new AlertState();
        s.on = on;
        s.checked = NOW - age;
        return s;
    }

    @Test
    public void theSignSaysTheState() {
        assertEquals(R.drawable.ic_tile_clear, AlertTile.icon(state(0, 0), NOW));
        assertEquals(R.drawable.ic_notify_alert, AlertTile.icon(state(1, 0), NOW));
        assertEquals(R.drawable.ic_tile_unknown, AlertTile.icon(new AlertState(), NOW));
        assertTrue(AlertTile.alert(state(1, 0), NOW));
        assertFalse(AlertTile.alert(state(0, 0), NOW));
        assertFalse(AlertTile.alert(new AlertState(), NOW));
    }

    @Test
    public void oldDataIsAQuestionMarkWhateverItSaid() {
        for (int on = 0; on <= 1; on++) {
            AlertState last = state(on, AlertState.STALE), old = state(on, AlertState.STALE + 1);
            assertEquals(on == 1 ? R.drawable.ic_notify_alert : R.drawable.ic_tile_clear, AlertTile.icon(last, NOW));
            assertEquals(R.drawable.ic_tile_unknown, AlertTile.icon(old, NOW));
            assertFalse(AlertTile.alert(old, NOW));
        }
    }

    @Test
    public void theTileAgreesWithTheWidgetsColors() {
        for (int on = -1; on <= 1; on++) for (long age : new long[]{0, AlertState.STALE, AlertState.STALE + 1}) {
            AlertState s = state(on, age);
            Palette k = Palette.of(s, NOW);
            int icon = AlertTile.icon(s, NOW);
            assertEquals(k == Palette.UNKNOWN, icon == R.drawable.ic_tile_unknown);
            assertEquals(k == Palette.CLEAR, icon == R.drawable.ic_tile_clear);
            assertEquals(k == Palette.RED, AlertTile.alert(s, NOW));
        }
    }

    @Test
    public void aTileThatWasNeverAddedKeepsNothingRunning() {
        FakeContext c = new FakeContext();
        assertFalse(AlertTile.added(c));
        assertFalse(AlertTile.watches(c));
    }
}
