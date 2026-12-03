// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.shizuku;

import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.input.IInputManager;
import android.view.Surface;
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

    // ---------------- T1: TRUSTED non-projection virtual display (Shizuku) ----------------
    private static Object sTrustedCallback;
    private static Surface sTrustedSurface;
    /** Last created trusted display id (-1 on failure) and last error. */
    public static int sLastDisplayId = -1;
    public static String sLastError = "";

    /** Create a TRUSTED, non-projection virtual display as shell (config-based IDisplayManager call). */
    public static String createTrustedVirtualDisplay(String name, int width, int height, int dpi) {
        sLastDisplayId = -1;
        sLastError = "";
        try {
            Object dm = displayManagerProxy();
            IVirtualDisplayCallback cb = new IVirtualDisplayCallback.Stub() {
                @Override public void onPaused() {}
                @Override public void onResumed() {}
                @Override public void onStopped() {}
            };
            sTrustedCallback = cb;
            if (sTrustedSurface == null) {
                SurfaceTexture st = new SurfaceTexture(0);
                sTrustedSurface = new Surface(st);
            }
            int flags = 0x1 | (1 << 6) | (1 << 10) | (1 << 11) | (1 << 12) | (1 << 13) | (1 << 15);
            Object config = buildVirtualDisplayConfig(name, width, height, dpi, sTrustedSurface, flags);
            if (config == null) {
                return "ERR cannot build VirtualDisplayConfig (class/builder mismatch)";
            }
            Method target = null;
            for (Method m : dm.getClass().getMethods()) {
                if (m.getName().equals("createVirtualDisplay") && m.getParameterTypes().length == 4) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                StringBuilder sb = new StringBuilder();
                for (Method m : dm.getClass().getMethods()) {
                    if (m.getName().equals("createVirtualDisplay")) {
                        sb.append(m.getParameterTypes().length).append(",");
                    }
                }
                return "ERR no 4-arg createVirtualDisplay; argcounts=" + sb;
            }
            Object res = target.invoke(dm, config, cb, null, "com.android.shell");
            sLastDisplayId = (res instanceof Integer) ? (Integer) res : -1;
            return "OK displayId=" + res + " flags=0x" + Integer.toHexString(flags);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            sLastError = c.getClass().getSimpleName() + ": " + c.getMessage();
            return "ERR " + sLastError;
        } catch (Throwable t) {
            sLastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return "ERR " + sLastError;
        }
    }

    /** Overload: create trusted VD rendering into a caller-provided Surface (e.g. external SurfaceView). */
    public static String createTrustedVirtualDisplay(String name, int width, int height, int dpi, Surface surface) {
        if (surface != null) {
            sTrustedSurface = surface;
        }
        return createTrustedVirtualDisplay(name, width, height, dpi);
    }

    /** Best-effort release of the last trusted virtual display created by this process. */
    public static void releaseTrustedVirtualDisplay() {
        try {
            Object dm = displayManagerProxy();
            Object cb = sTrustedCallback;
            if (dm == null || cb == null) return;
            for (Method m : dm.getClass().getMethods()) {
                if (m.getName().equals("releaseVirtualDisplay") && m.getParameterTypes().length == 1) {
                    m.invoke(dm, cb);
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Object buildVirtualDisplayConfig(String name, int width, int height, int dpi, Surface surface, int flags) {
        try {
            Class<?> builderCls = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
            Object builder;
            try {
                builder = builderCls.getConstructor(String.class, int.class, int.class, int.class)
                        .newInstance(name, width, height, dpi);
            } catch (NoSuchMethodException ns) {
                builder = builderCls.getConstructor(String.class, int.class, int.class, int.class, int.class)
                        .newInstance(name, width, height, dpi, 0);
            }
            try { builderCls.getMethod("setFlags", int.class).invoke(builder, flags); } catch (Throwable ig) { }
            try { builderCls.getMethod("setSurface", Surface.class).invoke(builder, surface); } catch (Throwable ig) { }
            return builderCls.getMethod("build").invoke(builder);
        } catch (Throwable t) {
            return null;
        }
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
