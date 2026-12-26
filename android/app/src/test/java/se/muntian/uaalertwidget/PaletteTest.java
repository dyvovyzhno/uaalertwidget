package se.muntian.uaalertwidget;

import static org.junit.Assert.assertSame;

import org.junit.Test;

public class PaletteTest {
    private static final long NOW = 1_000 * AlertState.MIN;

    private static AlertState state(int on, String level, long age) {
        AlertState s = new AlertState();
        s.on = on;
        s.kind = on == 1 ? "AIR" : "";
        s.level = level;
        s.checked = NOW - age;
        return s;
    }

    @Test
    public void theStateNowHasItsColor() {
        assertSame(Palette.CLEAR, Palette.of(state(0, "", 0), NOW));
        assertSame(Palette.AMBER, Palette.of(state(1, "Yellow", 5 * AlertState.MIN), NOW));
        assertSame(Palette.RED, Palette.of(state(1, "Red", 12 * AlertState.MIN), NOW));
    }

    @Test
    public void oldOrMissingDataIsGrayNotCalm() {
        assertSame(Palette.UNKNOWN, Palette.of(state(0, "", 13 * AlertState.MIN), NOW));
        assertSame(Palette.UNKNOWN, Palette.of(state(1, "Red", 13 * AlertState.MIN), NOW));
        assertSame("no data yet", Palette.UNKNOWN, Palette.of(new AlertState(), NOW));
    }
}
