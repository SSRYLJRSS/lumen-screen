// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.util;

/**
 * Pure, Android-free classification/selection of physical displays by AOSP {@code Display} type.
 *
 * <p>Type constants mirror {@code android.view.Display} (AOSP android 11..16):
 * {@code TYPE_UNKNOWN=0, TYPE_INTERNAL=1, TYPE_EXTERNAL=2, TYPE_WIFI=3, TYPE_OVERLAY=4, TYPE_VIRTUAL=5}.
 * Only a real {@code TYPE_EXTERNAL} display is a valid F2/F3 target; virtual / wifi / overlay /
 * internal / unknown-type displays are never selected, so input is never bound to a screen that
 * cannot host tasks.
 */
public final class DisplayClassifier {
    public static final int TYPE_UNKNOWN = 0;
    public static final int TYPE_INTERNAL = 1;
    public static final int TYPE_EXTERNAL = 2;
    public static final int TYPE_WIFI = 3;
    public static final int TYPE_OVERLAY = 4;
    public static final int TYPE_VIRTUAL = 5;

    private DisplayClassifier() {
    }

    public static boolean isExternal(int type) {
        return type == TYPE_EXTERNAL;
    }

    public static boolean isVirtual(int type) {
        return type == TYPE_VIRTUAL;
    }

    /** Types that must never be offered as a casting/input target. */
    public static boolean isExcluded(int type) {
        return type == TYPE_INTERNAL || type == TYPE_WIFI
                || type == TYPE_OVERLAY || type == TYPE_VIRTUAL;
    }

    /**
     * Picks the best external display from parallel arrays. Prefers a display that advertises
     * FLAG_PRESENTATION, then the lowest displayId for determinism. Unknown-type (-1) entries are
     * never selected. Returns the index, or -1 if no usable external display exists.
     */
    public static int selectExternal(int[] types, boolean[] presentation, int[] ids) {
        int best = -1;
        for (int k = 0; k < types.length; k++) {
            if (!isExternal(types[k])) {
                continue;
            }
            if (best < 0) {
                best = k;
                continue;
            }
            boolean bestPres = presentation[best];
            boolean curPres = presentation[k];
            if (curPres && !bestPres) {
                best = k;
            } else if (curPres == bestPres && ids[k] < ids[best]) {
                best = k;
            }
        }
        return best;
    }
}
