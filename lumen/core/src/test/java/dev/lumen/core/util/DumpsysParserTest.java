package dev.lumen.core.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DumpsysParserTest {
    private static final String DUMP =
            "DisplayDeviceInfo{\"内置屏幕\": ...}\n"
                    + "DisplayInfo{\"内置屏幕\", displayId 0, displayGroupId 0, type INTERNAL, "
                    + "uniqueId \"local:111\", app 1800 x 2880, canHostTasks true}\n"
                    + "DisplayInfo{\"Mi Monitor\", displayId 2, displayGroupId 0, type EXTERNAL, "
                    + "uniqueId \"local:4639175559211316228\", app 2560 x 1440, canHostTasks true}\n";

    @Test
    public void uniqueIdForExternal() {
        assertEquals("local:4639175559211316228", DumpsysParser.parseUniqueId(DUMP, 2));
    }

    @Test
    public void uniqueIdForInternal() {
        assertEquals("local:111", DumpsysParser.parseUniqueId(DUMP, 0));
    }

    @Test
    public void canHostTrue() {
        assertTrue(DumpsysParser.parseCanHostTasks(DUMP, 2));
    }

    @Test
    public void missingDisplayReturnsEmptyAndFalse() {
        assertEquals("", DumpsysParser.parseUniqueId(DUMP, 9));
        assertFalse(DumpsysParser.parseCanHostTasks(DUMP, 9));
    }

    @Test
    public void parseTypeExternalAndInternal() {
        assertEquals(2, DumpsysParser.parseType(DUMP, 2));
        assertEquals(1, DumpsysParser.parseType(DUMP, 0));
        assertEquals(-1, DumpsysParser.parseType(DUMP, 9));
    }
}
