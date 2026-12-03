// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

import java.util.ArrayList;
import java.util.List;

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

    public static final class Info {
        public int id;
        public String name = "";
        public boolean external;
        public int width;
        public int height;
        public float refresh;
        public int densityDpi;
        public String uniqueId = "";
        public boolean virtual;
        public List<ModeInfo> modes = new ArrayList<>();

        @Override
        public String toString() {
            return name + "#" + id + (external ? "(ext)" : "");
        }
    }

    public static List<Info> list(Context ctx) {
        List<Info> out = new ArrayList<>();
        DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) {
            return out;
        }
        for (Display d : dm.getDisplays()) {
            Info i = new Info();
            i.id = d.getDisplayId();
            i.name = String.valueOf(d.getName());
            int type = -1;
            try {
                Object t = Display.class.getMethod("getType").invoke(d);
                if (t instanceof Integer) {
                    type = (Integer) t;
                }
            } catch (Throwable ignored) {
            }
            boolean present = (d.getFlags() & Display.FLAG_PRESENTATION) != 0;
            // Hidden constants read reflectively: TYPE_EXTERNAL = 2, TYPE_VIRTUAL = 4.
            // Virtual displays (e.g. "受管理的虚拟显示器") must NOT be offered as F2/F3 targets:
            // binding input to one strands the pointer on an invisible screen.
            i.virtual = (type == 4)
                    || (type < 0 && !present && d.getDisplayId() != Display.DEFAULT_DISPLAY);
            i.external = (type == 2) || (present && !i.virtual);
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
                i.densityDpi = ctx.createDisplayContext(d).getResources().getDisplayMetrics().densityDpi;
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
}
