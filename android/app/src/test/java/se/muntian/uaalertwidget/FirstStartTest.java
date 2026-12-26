package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** Who is a new user, and what those who update from a version that gave everyone Kharkiv keep. */
public class FirstStartTest {
    private static final Region KYIV = new Region("31", "м. Київ", "31", "");
    private static final Region ZAPORIZHZHIA = new Region("564", "м. Запоріжжя та Запорізька територіальна громада", "564", "");

    private final FakeContext c = new FakeContext();

    private SharedPreferences.Editor saved(String file) {
        return c.getSharedPreferences(file, Context.MODE_PRIVATE).edit();
    }

    /** What a refresh of any earlier version leaves, also without internet. */
    private void refreshedBefore(Region r) {
        AlertState s = new AlertState();
        s.failed = true;
        s.save(c, r.id);
    }

    private static String ids(List<Region> l) {
        StringBuilder b = new StringBuilder();
        for (Region r : l) b.append(b.length() > 0 ? "," : "").append(r.id);
        return b.toString();
    }

    @Test
    public void aNewUserHasNoPlaceUntilOneIsChosen() {
        Places.setUp(c);
        assertTrue(Places.toChoose(c));
        assertEquals("", ids(Places.added(c)));
        assertNull("a widget asks, it does not guess", Region.forWidget(c, 5));

        // The app was opened, nothing chosen, and it starts again: by now it has saved things of its own.
        saved("notify").putString("channels", "20|uk|true").apply();
        Places.setUp(c);
        assertTrue(Places.toChoose(c));
        assertEquals("", ids(Places.added(c)));

        Places.add(c, KYIV);
        assertFalse(Places.toChoose(c));
        refreshedBefore(KYIV);
        Places.setUp(c);
        assertEquals("31", ids(Places.added(c)));
        assertNull(Region.forWidget(c, 5));
    }

    @Test
    public void aNewUserMayChooseForAWidgetFirst() {
        Places.setUp(c);
        Region.setForWidget(c, 5, KYIV);
        Places.chosen(c);
        Places.setUp(c);
        assertFalse(Places.toChoose(c));
        assertEquals("31", Region.forWidget(c, 5).id);
        assertEquals("", ids(Places.added(c)));
        assertNull("another widget asks for itself", Region.forWidget(c, 6));
    }

    @Test
    public void whoeverNeverChangedKharkivKeepsIt() {
        refreshedBefore(Region.KHARKIV);
        for (int start = 0; start < 2; start++) {
            Places.setUp(c);
            assertFalse(Places.toChoose(c));
            assertEquals("1293", ids(Places.added(c)));
            Region w = Region.forWidget(c, 5);
            assertEquals("1293", w.id);
            assertEquals("the same push topics", Region.KHARKIV.chain, w.chain);
            assertEquals(Region.KHARKIV.name, w.name);
        }
    }

    @Test
    public void anUpdateKeepsPlacesWidgetsAndNotifications() {
        saved("places").putString("added", Places.format(Arrays.asList(Region.KHARKIV, KYIV))).putInt("n1293", 1).putInt("n31", 2).putInt("n_next", 3).apply();
        Region.setForWidget(c, 7, ZAPORIZHZHIA);
        Notifier.setMode(c, "1293", Notifier.SILENT);
        Notifier.setMode(c, "31", Notifier.OFF);
        Places.setUp(c);
        assertFalse(Places.toChoose(c));
        assertEquals("1293,31", ids(Places.added(c)));
        assertEquals("564", Region.forWidget(c, 7).id);
        assertEquals("a widget without a place of its own", "1293", Region.forWidget(c, 8).id);
        assertEquals(Notifier.SILENT, Notifier.mode(c, "1293"));
        assertEquals(Notifier.OFF, Notifier.mode(c, "31"));
        assertEquals("the same group in Android's settings", "g002_31", Notifier.groupId(c, "31"));
    }

    @Test
    public void aDefaultSetBefore16Stays() {
        saved("regions").putString("def_id", "31").putString("def_name", KYIV.name).putString("def_chain", "31").apply();
        saved("notify").putBoolean("sound", false).apply();
        Places.setUp(c);
        assertFalse(Places.toChoose(c));
        assertEquals("31", ids(Places.added(c)));
        assertEquals("31", Region.forWidget(c, 5).id);
        assertEquals(Notifier.SILENT, Notifier.mode(c, "31"));
    }

    @Test
    public void whoeverRemovedEveryPlaceIsNotAskedAsANewUser() {
        saved("places").putString("added", "[]").apply();
        Places.setUp(c);
        assertFalse(Places.toChoose(c));
        assertEquals("", ids(Places.added(c)));
    }
}
