// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DisplayClassifierTest {
    @Test
    public void aospTypeConstants() {
        assertEquals(2, DisplayClassifier.TYPE_EXTERNAL);
        assertEquals(3, DisplayClassifier.TYPE_WIFI);
        assertEquals(4, DisplayClassifier.TYPE_OVERLAY);
        assertEquals(5, DisplayClassifier.TYPE_VIRTUAL);
    }

    @Test
    public void onlyExternalIsExternal() {
        assertTrue(DisplayClassifier.isExternal(2));
        assertFalse(DisplayClassifier.isExternal(1));
        assertFalse(DisplayClassifier.isExternal(3));
        assertFalse(DisplayClassifier.isExternal(4));
        assertFalse(DisplayClassifier.isExternal(5));
    }

    @Test
    public void virtualIsFiveNotOverlay() {
        assertTrue(DisplayClassifier.isVirtual(5));
        assertFalse(DisplayClassifier.isVirtual(4));
    }

    @Test
    public void selectPrefersPresentationThenLowestId() {
        int[] types = {2, 2, 5, 1};
        boolean[] pres = {false, true, true, true};
        int[] ids = {9, 7, 3, 0};
        assertEquals(1, DisplayClassifier.selectExternal(types, pres, ids));
    }

    @Test
    public void selectLowestIdWhenPresentationEqual() {
        int[] types = {2, 2};
        boolean[] pres = {true, true};
        int[] ids = {12, 4};
        assertEquals(1, DisplayClassifier.selectExternal(types, pres, ids));
    }

    @Test
    public void noExternalReturnsMinusOne() {
        int[] types = {5, 1, 4, 3};
        boolean[] pres = {true, true, true, true};
        int[] ids = {2, 0, 3, 4};
        assertEquals(-1, DisplayClassifier.selectExternal(types, pres, ids));
    }

    @Test
    public void unknownTypeNeverSelected() {
        int[] types = {-1, 0};
        boolean[] pres = {true, true};
        int[] ids = {2, 0};
        assertEquals(-1, DisplayClassifier.selectExternal(types, pres, ids));
    }
}
