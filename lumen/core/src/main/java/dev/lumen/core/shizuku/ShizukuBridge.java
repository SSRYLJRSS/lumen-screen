// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.shizuku;

import android.content.pm.PackageManager;
import android.hardware.input.IInputManager;
import android.os.IBinder;

import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/**
 * Thin bridge to Shizuku: permission + system-service binders wrapped so calls run as shell.
 * Display parameter changes use IWindowManager / IDisplayManager exactly like the proven
 * android-display-extend approach (shell uid), which is what actually works on HyperOS.
 */
public final class ShizukuBridge {
    private static IInputManager inputManager;

    private ShizukuBridge() {
    }

    public static boolean available() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission(int requestCode) {
        try {
            Shizuku.requestPermission(requestCode);
        } catch (Throwable ignored) {
        }
    }

    public static synchronized IInputManager inputManager() {
        if (inputManager == null) {
            IBinder binder = SystemServiceHelper.getSystemService("input");
            inputManager = IInputManager.Stub.asInterface(new ShizukuBinderWrapper(binder));
        }
        return inputManager;
    }

    // ---------------- IWindowManager (resolution / dpi / rotation) ----------------

    private static Object iwm() throws Exception {
        IBinder binder = SystemServiceHelper.getSystemService("window");
        Class<?> stub = Class.forName("android.view.IWindowManager$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, new ShizukuBinderWrapper(binder));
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
                return "ERR " + name + " not found (argc=" + argc + ")";
            }
            m.invoke(obj, args);
            return "OK " + name;
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            return "ERR " + name + " " + c.getClass().getSimpleName() + ": " + c.getMessage();
        } catch (Throwable t) {
            return "ERR " + name + " " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    public static String setForcedSize(int displayId, int width, int height) {
        try {
            return call(iwm(), "setForcedDisplaySize", 3, displayId, width, height);
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }

    public static String clearForcedSize(int displayId) {
        try {
            return call(iwm(), "clearForcedDisplaySize", 1, displayId);
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }

    public static String setDensity(int displayId, int dpi) {
        try {
            return call(iwm(), "setForcedDisplayDensityForUser", 3, displayId, dpi, 0);
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }

    public static String clearDensity(int displayId) {
        try {
            return call(iwm(), "clearForcedDisplayDensityForUser", 2, displayId, 0);
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }

    public static String setRotation(int displayId, int rotation) {
        try {
            Object wm = iwm();
            String r = call(wm, "setIgnoreOrientationRequest", 2, displayId, true);
            call(wm, "setFixedToUserRotation", 2, displayId, 2);
            String f = call(wm, "freezeDisplayRotation", 3, displayId, rotation, "lumen");
            if (f.startsWith("ERR")) {
                f = call(wm, "freezeDisplayRotation", 2, displayId, rotation);
            }
            return r + " | " + f;
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }

    public static String clearRotation(int displayId) {
        try {
            Object wm = iwm();
            call(wm, "setIgnoreOrientationRequest", 2, displayId, false);
            call(wm, "setFixedToUserRotation", 2, displayId, 0);
            String t2 = call(wm, "thawDisplayRotation", 2, displayId, "lumen");
            if (t2.startsWith("ERR")) {
                t2 = call(wm, "thawDisplayRotation", 1, displayId);
            }
            return t2;
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }

    // ---------------- IDisplayManager (preferred mode: resolution + refresh) ----------------

    private static Object displayManagerProxy() throws Exception {
        IBinder binder = SystemServiceHelper.getSystemService("display");
        Class<?> stub = Class.forName("android.hardware.display.IDisplayManager$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, new ShizukuBinderWrapper(binder));
    }

    private static Object buildMode(int modeId, int width, int height, float refresh) throws Exception {
        Class<?> modeCls = Class.forName("android.view.Display$Mode");
        try {
            return modeCls.getConstructor(int.class, int.class, float.class).newInstance(width, height, refresh);
        } catch (NoSuchMethodException ns) {
            return modeCls.getConstructor(int.class, int.class, int.class, float.class)
                    .newInstance(modeId, width, height, refresh);
        }
    }

    public static String setPreferredMode(int displayId, int modeId, int width, int height, float refresh) {
        try {
            Object dm = displayManagerProxy();
            Class<?> modeCls = Class.forName("android.view.Display$Mode");
            Object mode = buildMode(modeId, width, height, refresh);
            Method setter = null;
            int argc = 0;
            for (Method m : dm.getClass().getMethods()) {
                if (m.getName().equals("setUserPreferredDisplayMode")) {
                    setter = m;
                    argc = m.getParameterTypes().length;
                    if (argc == 2) {
                        break;
                    }
                }
            }
            if (setter == null) {
                return "ERR setUserPreferredDisplayMode not found";
            }
            if (argc == 3) {
                setter.invoke(dm, displayId, mode, true); // storeMode=true (P0-2): persist preference
            } else {
                setter.invoke(dm, displayId, mode);
            }
            return "OK mode " + width + "x" + height + "@" + refresh;
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            return "ERR " + c.getClass().getSimpleName() + ": " + c.getMessage();
        } catch (Throwable t) {
            return "ERR " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    public static String resetPreferredMode(int displayId) {
        try {
            Object dm = displayManagerProxy();
            Method reset = null;
            for (Method m : dm.getClass().getMethods()) {
                if (m.getName().equals("resetUserPreferredDisplayMode")) {
                    reset = m;
                    break;
                }
            }
            if (reset != null) {
                if (reset.getParameterTypes().length == 1) {
                    reset.invoke(dm, displayId);
                } else {
                    reset.invoke(dm, displayId, false);
                }
                return "OK reset mode";
            }
            Method setter = null;
            for (Method m : dm.getClass().getMethods()) {
                if (m.getName().equals("setUserPreferredDisplayMode")) {
                    setter = m;
                    break;
                }
            }
            if (setter != null) {
                if (setter.getParameterTypes().length == 2) {
                    setter.invoke(dm, displayId, new Object[]{null});
                } else {
                    setter.invoke(dm, displayId, null, false);
                }
                return "OK reset mode (null)";
            }
            return "ERR no reset method";
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            return "ERR " + c.getClass().getSimpleName() + ": " + c.getMessage();
        } catch (Throwable t) {
            return "ERR " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }
}
