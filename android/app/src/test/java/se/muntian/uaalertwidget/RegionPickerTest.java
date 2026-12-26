package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The list of places, from the copy inside the app: what a first start without internet shows. */
public class RegionPickerTest {
    private static RegionPickerActivity.Node ownCopy() throws Exception {
        return RegionPickerActivity.tree(new String(Files.readAllBytes(Paths.get("src/main/assets/regions.json")), StandardCharsets.UTF_8));
    }

    private static Region find(String name) throws Exception {
        List<RegionPickerActivity.Node> all = new ArrayList<>();
        RegionPickerActivity.flatten(ownCopy(), all);
        for (RegionPickerActivity.Node n : all) if (n.name.equals(name)) return n.region();
        throw new AssertionError("no " + name);
    }

    @Test
    public void theAppsOwnCopyHasEveryPlaceOnce() throws Exception {
        List<RegionPickerActivity.Node> all = new ArrayList<>();
        RegionPickerActivity.flatten(ownCopy(), all);
        assertTrue("oblasts, districts and communities: " + all.size(), all.size() > 1500);
        Set<String> ids = new HashSet<>();
        for (RegionPickerActivity.Node n : all) {
            assertTrue(n.name + " twice", ids.add(n.id));
            assertTrue(n.id, n.id.matches("\\d+"));
            assertFalse(n.name.isEmpty());
        }
        assertFalse("the source's test region", ids.contains("0"));
    }

    @Test
    public void citiesFirstThenOblastsByName() throws Exception {
        List<String> top = new ArrayList<>();
        for (RegionPickerActivity.Node n : ownCopy().kids) top.add(new Region(n.id, n.name, n.id, "").shortName());
        assertEquals(List.of("Запоріжжя", "Київ", "Миколаїв", "Харків", "Автономна Республіка Крим", "Вінницька область"), top.subList(0, 6));
        assertEquals("Чернігівська область", top.get(top.size() - 1));
    }

    @Test
    public void aCommunityCarriesItsDistrictAndOblast() throws Exception {
        Region r = find("Липецька територіальна громада");
        assertEquals("Харківський район, Харківська область", r.parents);
        assertEquals(3, r.ids().length);
        assertEquals("22", r.ids()[2]);
        assertEquals(Region.KHARKIV.chain, find(Region.KHARKIV.name).chain);
    }

    @Test
    public void aBrokenListIsRefused() {
        assertNull(RegionPickerActivity.tree(null));
        assertNull(RegionPickerActivity.tree(""));
        assertNull(RegionPickerActivity.tree("<html>"));
        assertNull(RegionPickerActivity.tree("{\"states\":[]}"));
        assertNull(RegionPickerActivity.tree("{\"states\":[{\"regionId\":\"1\"}]}"));
    }
}
