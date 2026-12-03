// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

import dev.lumen.core.shizuku.Permissions;
import dev.lumen.core.shizuku.ShizukuBridge;

/**
 * F1 display parameter control for a specific display id.
 *
 * Resolution / density / rotation: the app calls IWindowManager itself after granting
 * WRITE_SECURE_SETTINGS to itself via Shizuku/root (the technique that actually works on
 * HyperOS). If that fails we fall back to calling the same IWindowManager through Shizuku
 * (shell uid). Every attempt's literal result is returned so the UI can show what happened.
 */
public final class DisplayConfig {
    private DisplayConfig() {
    }

    public static String setSize(int displayId, int w, int h) {
        String g = Permissions.ensureWriteSecureSettings();
        String r = WindowManagerBridge.setForcedSize(displayId, w, h);
        if (r.startsWith("OK")) {
            return g + " | " + r;
        }
        String r2 = ShizukuBridge.setForcedSize(displayId, w, h);
        return g + " | app:" + r + " | shizuku:" + r2;
    }

    public static String resetSize(int displayId) {
        Permissions.ensureWriteSecureSettings();
        String r = WindowManagerBridge.clearForcedSize(displayId);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.clearForcedSize(displayId);
    }

    public static String setDensity(int displayId, int dpi) {
        String g = Permissions.ensureWriteSecureSettings();
        String r = WindowManagerBridge.setDensity(displayId, dpi);
        if (r.startsWith("OK")) {
            return g + " | " + r;
        }
        String r2 = ShizukuBridge.setDensity(displayId, dpi);
        return g + " | app:" + r + " | shizuku:" + r2;
    }

    public static String resetDensity(int displayId) {
        Permissions.ensureWriteSecureSettings();
        String r = WindowManagerBridge.clearDensity(displayId);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.clearDensity(displayId);
    }

    public static String setRotation(int displayId, int degrees) {
        int idx = Math.max(0, Math.min(3, degrees / 90));
        Permissions.ensureWriteSecureSettings();
        String r = WindowManagerBridge.setRotation(displayId, idx);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.setRotation(displayId, idx);
    }

    public static String resetRotation(int displayId) {
        Permissions.ensureWriteSecureSettings();
        String r = WindowManagerBridge.clearRotation(displayId);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.clearRotation(displayId);
    }

    /** Switch the display to a specific mode (resolution/refresh) via Shizuku IDisplayManager. */
    public static String setModePref(int displayId, int modeId, int width, int height, float refresh) {
        return ShizukuBridge.setPreferredMode(displayId, modeId, width, height, refresh);
    }

    public static String resetModePref(int displayId) {
        return ShizukuBridge.resetPreferredMode(displayId);
    }

    /** Legacy helper: resolve a mode id to its size/refresh and apply it. */
    public static String setPreferredMode(Context ctx, int displayId, int modeId) {
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) {
                return "ERR no DisplayManager";
            }
            Display d = dm.getDisplay(displayId);
            if (d == null) {
                return "ERR no display " + displayId;
            }
            for (Display.Mode m : d.getSupportedModes()) {
                if (m.getModeId() == modeId) {
                    return ShizukuBridge.setPreferredMode(
                            displayId, modeId, m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate());
                }
            }
            return "ERR mode " + modeId + " not found";
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }
}
