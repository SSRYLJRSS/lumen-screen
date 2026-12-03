// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import java.lang.reflect.Method;

/**
 * Calls IWindowManager from the app process itself (android.view.WindowManagerGlobal).
 * Display size / density / rotation changes require WRITE_SECURE_SETTINGS; we grant that to
 * ourselves once via Shizuku/root (see Permissions), which is the same approach MoniTune uses and
 * is what actually takes effect on HyperOS (root/shell `wm ... -d` and binder-as-shell do not).
 */
public final class WindowManagerBridge {
    private WindowManagerBridge() {
    }

    private static Object iwm() throws Exception {
        Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
        Method get = wmg.getMethod("getWindowManagerService");
        return get.invoke(null);
    }

    private static Method findMethod(Object obj, String name, int argc) {
        for (Method m : obj.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == argc) {
                return m;
            }
        }
        return null;
    }

    private static String call(Object obj, String name, int argc, Object... args) {
        try {
            Method m = findMethod(obj, name, argc);
            if (m == null) {
                return "ERR " + name + " not found(argc=" + argc + ")";
            }
            Object ret = m.invoke(obj, args);
            return "OK " + name + (ret instanceof Boolean ? ("=" + ret) : "");
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            return "ERR " + name + " " + c.getClass().getSimpleName() + ": " + c.getMessage();
        } catch (Throwable t) {
            return "ERR " + name + " " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    public static String setForcedSize(int displayId, int w, int h) {
        try {
            return call(iwm(), "setForcedDisplaySize", 3, displayId, w, h);
        } catch (Throwable t) {
            return "ERR iwm " + t;
        }
    }

    public static String clearForcedSize(int displayId) {
        try {
            return call(iwm(), "clearForcedDisplaySize", 1, displayId);
        } catch (Throwable t) {
            return "ERR iwm " + t;
        }
    }

    public static String setDensity(int displayId, int dpi) {
        try {
            return call(iwm(), "setForcedDisplayDensityForUser", 3, displayId, dpi, 0);
        } catch (Throwable t) {
            return "ERR iwm " + t;
        }
    }

    public static String clearDensity(int displayId) {
        try {
            return call(iwm(), "clearForcedDisplayDensityForUser", 2, displayId, 0);
        } catch (Throwable t) {
            return "ERR iwm " + t;
        }
    }

    public static String setRotation(int displayId, int rotation) {
        try {
            Object wm = iwm();
            call(wm, "setIgnoreOrientationRequest", 2, displayId, true);
            call(wm, "setFixedToUserRotation", 2, displayId, 2);
            String f = call(wm, "freezeDisplayRotation", 3, displayId, rotation, "lumen");
            if (f.startsWith("ERR")) {
                f = call(wm, "freezeDisplayRotation", 2, displayId, rotation);
            }
            return f;
        } catch (Throwable t) {
            return "ERR iwm " + t;
        }
    }

    public static String clearRotation(int displayId) {
        try {
            Object wm = iwm();
            call(wm, "setIgnoreOrientationRequest", 2, displayId, false);
            call(wm, "setFixedToUserRotation", 2, displayId, 0);
            String f = call(wm, "thawDisplayRotation", 2, displayId, "lumen");
            if (f.startsWith("ERR")) {
                f = call(wm, "thawDisplayRotation", 1, displayId);
            }
            return f;
        } catch (Throwable t) {
            return "ERR iwm " + t;
        }
    }
}
