// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.Display;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.lumen.core.shell.Shell;
import dev.lumen.core.util.DisplayClassifier;
import dev.lumen.core.util.DumpsysParser;

/** Enumerates logical displays via the framework DisplayManager (no Shizuku needed). */
public final class DisplayRepository {
    private DisplayRepository() {
    }

    public static final class ModeInfo {
        public int modeId;
        public int width;
        public int height;
        public float refresh;
    }

    /** Real active mode read back from the system (cmd display get-active-mode). */
    public static final class Active {
        public int modeId = -1;
        public int width;
        public int height;
        public float refresh;
    }

    public static final class Info {
        public int id;
        public String name = "";
        public boolean external;
        public boolean virtual;
        /** Raw AOSP Display type (DisplayClassifier.TYPE_*), or -1 if unknown. */
        public int type = -1;
        /** Whether the display advertises Display.FLAG_PRESENTATION. */
        public boolean presentation;
        public int width;
        public int height;
        public float refresh;
        public int densityDpi;
        public String uniqueId = "";
        public List<ModeInfo> modes = new ArrayList<>();

        @Override
        public String toString() {
            return name + "#" + id + (external ? "(ext)" : "");
        }
    }

    private static final Pattern ACTIVE =
            Pattern.compile("(\\d+)x(\\d+).*?([0-9.]+)\\s*Hz");

    /**
     * Reads the *real* active mode (P1-2). Display.getMode() on HyperOS returns the default/highest
     * reported rate, not necessarily the mode the compositor is actually driving, so we query the
     * system directly and fall back to Display.getMode() if the shell is unavailable.
     */
    public static Active active(Context ctx, int displayId) {
        Active a = new Active();
        try {
            String out = Shell.exec("cmd display get-active-mode " + displayId);
            if (out != null) {
                Matcher m = ACTIVE.matcher(out);
                if (m.find()) {
                    a.width = Integer.parseInt(m.group(1));
                    a.height = Integer.parseInt(m.group(2));
                    a.refresh = Float.parseFloat(m.group(3));
                    return a;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm == null ? null : dm.getDisplay(displayId);
            Display.Mode mm = d == null ? null : d.getMode();
            if (mm != null) {
                a.modeId = mm.getModeId();
                a.width = mm.getPhysicalWidth();
                a.height = mm.getPhysicalHeight();
                a.refresh = mm.getRefreshRate();
            }
        } catch (Throwable ignored) {
        }
        return a;
    }

    public static List<Info> list(Context ctx) {
        List<Info> out = new ArrayList<>();
        DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) {
            return out;
        }
        String dump = null;
        boolean dumpTried = false;
        for (Display d : dm.getDisplays()) {
            Info i = new Info();
            i.id = d.getDisplayId();
            i.name = String.valueOf(d.getName());
            int type = readType(d);
            boolean present = (d.getFlags() & Display.FLAG_PRESENTATION) != 0;
            if (type < 0) {
                if (!dumpTried) {
                    dumpTried = true;
                    try {
                        dump = Shell.exec("dumpsys display");
                    } catch (Throwable ignored) {
                    }
                }
                type = DumpsysParser.parseType(dump, i.id);
            }
            i.type = type;
            i.presentation = present;
            // AOSP: TYPE_INTERNAL=1, TYPE_EXTERNAL=2, TYPE_WIFI=3, TYPE_OVERLAY=4, TYPE_VIRTUAL=5.
            // Only a real TYPE_EXTERNAL display is a valid F2/F3 target. Virtual / wifi / overlay /
            // internal / unknown-type displays are never offered (binding input to a virtual display
            // strands the pointer on an invisible screen).
            i.virtual = DisplayClassifier.isVirtual(type);
            i.external = DisplayClassifier.isExternal(type);
            Display.Mode m = d.getMode();
            if (m != null) {
                i.width = m.getPhysicalWidth();
                i.height = m.getPhysicalHeight();
                i.refresh = m.getRefreshRate();
            } else {
                i.width = d.getWidth();
                i.height = d.getHeight();
                i.refresh = d.getRefreshRate();
            }
            try {
                DisplayMetrics dmMetrics = new DisplayMetrics();
                d.getRealMetrics(dmMetrics);
                i.densityDpi = dmMetrics.densityDpi;
                if (i.densityDpi <= 0) {
                    i.densityDpi = ctx.createDisplayContext(d).getResources().getDisplayMetrics().densityDpi;
                }
            } catch (Throwable t) {
                i.densityDpi = 0;
            }
            i.uniqueId = "";
            i.modes = new ArrayList<>();
            try {
                for (Display.Mode mm : d.getSupportedModes()) {
                    ModeInfo mi = new ModeInfo();
                    mi.modeId = mm.getModeId();
                    mi.width = mm.getPhysicalWidth();
                    mi.height = mm.getPhysicalHeight();
                    mi.refresh = mm.getRefreshRate();
                    i.modes.add(mi);
                }
            } catch (Throwable ignored) {
            }
            out.add(i);
        }
        return out;
    }

    /** Hidden {@code Display.getType()}: reflection; returns -1 when unavailable. */
    private static int readType(Display d) {
        try {
            Object t = Display.class.getMethod("getType").invoke(d);
            if (t instanceof Integer) {
                return (Integer) t;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /**
     * Single source of truth for the F2/F3 target display: the best physical external monitor.
     * Returns null when none can be determined; callers must treat that as "no external display"
     * and must NOT fall back to a non-external display.
     */
    public static Info findExternal(Context ctx) {
        return pickExternal(list(ctx));
    }

    /**
     * Selects the best physical external display from an already-enumerated list (see
     * {@link DisplayClassifier#selectExternal}). Returns null when none is usable. UI code that
     * already holds {@code list(ctx)} should reuse this instead of re-implementing the predicate.
     */
    public static Info pickExternal(List<Info> all) {
        int n = all.size();
        int[] types = new int[n];
        boolean[] pres = new boolean[n];
        int[] ids = new int[n];
        for (int k = 0; k < n; k++) {
            Info i = all.get(k);
            types[k] = i.type;
            pres[k] = i.presentation;
            ids[k] = i.id;
        }
        int idx = DisplayClassifier.selectExternal(types, pres, ids);
        return idx < 0 ? null : all.get(idx);
    }
}
