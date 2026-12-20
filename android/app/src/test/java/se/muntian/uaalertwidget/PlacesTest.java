package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class PlacesTest {
    private static Region place(String id) {
        return new Region(id, "name " + id, id + ",d,o", "district, oblast");
    }

    private static String ids(List<Region> l) {
        StringBuilder b = new StringBuilder();
        for (Region r : l) b.append(b.length() > 0 ? "," : "").append(r.id);
        return b.toString();
    }

    @Test
    public void addedFirstThenWidgetsEachOnce() {
        List<Region> added = Arrays.asList(place("1293"), place("31"));
        List<Region> widgets = Arrays.asList(place("1293"), place("500"), place("500"), place("31"));
        assertEquals("1293,31,500", ids(Places.merge(added, widgets)));
    }

    @Test
    public void widgetsAloneOrNothing() {
        assertEquals("7,8", ids(Places.merge(Collections.emptyList(), Arrays.asList(place("7"), place("8"), place("7")))));
        assertEquals("", ids(Places.merge(Collections.emptyList(), Collections.emptyList())));
    }

    @Test
    public void savedListReadsBack() throws Exception {
        List<Region> l = Places.parse(Places.format(Arrays.asList(Region.KHARKIV, place("31"))));
        assertEquals(2, l.size());
        Region k = l.get(0);
        assertEquals("1293", k.id);
        assertEquals(Region.KHARKIV.name, k.name);
        assertEquals("1293", k.chain);
        assertEquals("", k.parents);
        assertEquals("31,d,o", l.get(1).chain);
        assertEquals("district, oblast", l.get(1).parents);
    }
}
