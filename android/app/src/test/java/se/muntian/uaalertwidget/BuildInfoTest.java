package se.muntian.uaalertwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class BuildInfoTest {
    private static final String SHA = "ab3fdb8c0a1e2f3a4b5c6d7e8f9a0b1c2d3e4f5a";

    @Test
    public void shortCommit() {
        assertEquals("ab3fdb8", BuildInfo.shortCommit(SHA));
        assertEquals("ab3fdb8-dirty", BuildInfo.shortCommit(SHA + "-dirty"));
        assertNull(BuildInfo.shortCommit(""));
        assertNull(BuildInfo.shortCommit(null));
    }

    @Test
    public void commitUrl() {
        assertEquals("https://github.com/dyvovyzhno/uaalertwidget/commit/" + SHA,
                BuildInfo.commitUrl("dyvovyzhno/uaalertwidget", SHA));
        // Local changes: the commit alone is not what was built.
        assertNull(BuildInfo.commitUrl("dyvovyzhno/uaalertwidget", SHA + "-dirty"));
        assertNull(BuildInfo.commitUrl("", SHA));
        assertNull(BuildInfo.commitUrl("dyvovyzhno/uaalertwidget", ""));
    }
}
