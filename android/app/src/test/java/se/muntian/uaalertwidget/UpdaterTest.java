package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class UpdaterTest {
    private static final String TRUSTED = "https://github.com/me/app-releases/releases/download/";

    private static JSONObject release(String tag, String... assets) throws Exception {
        JSONArray a = new JSONArray();
        for (int i = 0; i < assets.length; i += 2) a.put(new JSONObject().put("name", assets[i]).put("browser_download_url", assets[i + 1]));
        return new JSONObject().put("tag_name", tag).put("assets", a);
    }

    @Test
    public void aNewerReleaseIsOffered() throws Exception {
        Updater.Release r = Updater.parse(release("v1.5", "UAAlertsWidget-1.5-6.apk", TRUSTED + "v1.5/UAAlertsWidget-1.5-6.apk"), 5, TRUSTED);
        assertNotNull(r);
        assertEquals(6, r.code);
        assertEquals("1.5", r.name);
        assertEquals(TRUSTED + "v1.5/UAAlertsWidget-1.5-6.apk", r.url);
    }

    @Test
    public void theSameOrAnOlderOneIsNot() throws Exception {
        assertNull(Updater.parse(release("v1.4", "UAAlertsWidget-1.4-5.apk", TRUSTED + "v1.4/UAAlertsWidget-1.4-5.apk"), 5, TRUSTED));
        assertNull(Updater.parse(release("v1.3", "UAAlertsWidget-1.3-4.apk", TRUSTED + "v1.3/UAAlertsWidget-1.3-4.apk"), 5, TRUSTED));
    }

    @Test
    public void apksFromAnywhereElseAreIgnored() throws Exception {
        assertNull(Updater.parse(release("v9", "UAAlertsWidget-9-99.apk", "https://evil.example/UAAlertsWidget-9-99.apk"), 5, TRUSTED));
        assertNull(Updater.parse(release("v9", "UAAlertsWidget-9-99.apk", "https://github.com/someone-else/x/releases/download/v9/a-99.apk"), 5, TRUSTED));
    }

    @Test
    public void otherFilesAndOddNamesAreSkipped() throws Exception {
        Updater.Release r = Updater.parse(release("v1.5",
                "notes.txt", TRUSTED + "v1.5/notes.txt",
                "UAAlertsWidget-1.5-99999999999.apk", TRUSTED + "v1.5/big.apk",
                "UAAlertsWidget-1.5-6.apk", TRUSTED + "v1.5/UAAlertsWidget-1.5-6.apk"), 5, TRUSTED);
        assertNotNull(r);
        assertEquals(6, r.code);
        assertNull(Updater.parse(new JSONObject().put("tag_name", "v1"), 5, TRUSTED));
    }
}
