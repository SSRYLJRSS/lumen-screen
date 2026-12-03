package dev.lumen.core.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ModePickerTest {
    @Test
    public void picksHighestRefreshForSize() {
        int[][] modes = {
                {4, 1800, 2880, 60000},
                {5, 2560, 1440, 60000},
                {6, 2560, 1440, 144000},
                {7, 2560, 1440, 120000},
        };
        assertEquals(6, ModePicker.pickHighestRefresh(modes, 2560, 1440));
        assertEquals(4, ModePicker.pickHighestRefresh(modes, 1800, 2880));
        assertEquals(-1, ModePicker.pickHighestRefresh(modes, 1280, 720));
    }

    @Test
    public void formatsHumanSize() {
        assertEquals("2560×1440", ModePicker.humanSize(2560, 1440));
    }

    @Test
    public void formatsRefresh() {
        assertEquals("60Hz", ModePicker.refreshLabel(60000));
        assertEquals("59.94Hz", ModePicker.refreshLabel(59940));
    }

    @Test
    public void handlesNullAndMalformedRows() {
        assertEquals(-1, ModePicker.pickHighestRefresh(null, 1, 1));
        int[][] modes = new int[][]{
                null,
                new int[]{1},
                new int[]{2, 100, 100},
                new int[]{3, 100, 100, 90000},
        };
        assertEquals(3, ModePicker.pickHighestRefresh(modes, 100, 100));
        assertEquals(-1, ModePicker.pickHighestRefresh(modes, 999, 999));
    }

    @Test
    public void moreRefreshAndSize() {
        assertEquals("144Hz", ModePicker.refreshLabel(144000));
        assertEquals("120Hz", ModePicker.refreshLabel(120000));
        assertEquals("60288Hz", ModePicker.refreshLabel(60288000));
        assertEquals("0×0", ModePicker.humanSize(0, 0));
    }
}
