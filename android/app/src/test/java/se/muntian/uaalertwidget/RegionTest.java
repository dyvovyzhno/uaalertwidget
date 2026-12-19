package se.muntian.uaalertwidget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RegionTest {
    private static String shortOf(String name) {
        return new Region("1", name, "1", "").shortName();
    }

    @Test
    public void ukrainianShortNames() {
        assertEquals("Харків", shortOf("м. Харків та Харківська територіальна громада"));
        assertEquals("Агрономічна громада", shortOf("Агрономічна територіальна громада"));
        assertEquals("смт Буди", shortOf("смт Буди та Будянська територіальна громада"));
        assertEquals("Харківська область", shortOf("Харківська область"));
    }

    @Test
    public void englishShortNames() {
        assertEquals("Kharkiv city", Region.englishShort("Kharkiv city and Kharkiv territorial community"));
        assertEquals("Ahronomichne community", Region.englishShort("Ahronomichne territorial community"));
        assertEquals("Kharkivska oblast", Region.englishShort("Kharkivska oblast"));
    }

    @Test
    public void chainOfIds() {
        assertArrayEquals(new String[]{"c1", "d1", "o1"}, new Region("c1", "x", "c1,d1,o1", "").ids());
    }

    @Test
    public void searchIgnoresCaseAndApostropheKind() {
        String place = RegionPickerActivity.fold("Кам’янське");
        assertTrue(place.contains(RegionPickerActivity.fold("кам'ян")));
        assertTrue(place.contains(RegionPickerActivity.fold("КАМʼЯН")));
    }
}
