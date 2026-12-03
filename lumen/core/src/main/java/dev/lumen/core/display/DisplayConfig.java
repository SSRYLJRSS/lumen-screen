// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

import dev.lumen.core.shizuku.Permissions;
import dev.lumen.core.shizuku.ShizukuBridge;
import dev.lumen.core.shell.Shell;

/**
 * F1 display parameter control for a specific display id.
 *
 * Resolution / density / rotation: the app calls IWindowManager itself after verifying it really
 * holds WRITE_SECURE_SETTINGS (granted once via Shizuku/root). If that fails we fall back to the
 * same IWindowManager call through Shizuku (shell uid). Every attempt's literal result is returned
 * so the UI can show what actually happened. See report P0-1/P0-3/P0-4/P1-1/P1-16.
 */
public final class DisplayConfig {
    private DisplayConfig() {
    }

    public static String setSize(Context ctx, int displayId, int w, int h) {
        String g = Permissions.ensureWriteSecureSettings(ctx);
        String r = WindowManagerBridge.setForcedSize(displayId, w, h);
        if (r.startsWith("OK")) {
            return g + " | " + r;
        }
        return g + " | app:" + r + " | shizuku:" + ShizukuBridge.setForcedSize(displayId, w, h);
    }

    public static String resetSize(Context ctx, int displayId) {
        Permissions.ensureWriteSecureSettings(ctx);
        String r = WindowManagerBridge.clearForcedSize(displayId);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.clearForcedSize(displayId);
    }

    public static String setDensity(Context ctx, int displayId, int dpi) {
        String g = Permissions.ensureWriteSecureSettings(ctx);
        String r = WindowManagerBridge.setDensity(displayId, dpi);
        if (r.startsWith("OK")) {
            return g + " | " + r;
        }
        return g + " | app:" + r + " | shizuku:" + ShizukuBridge.setDensity(displayId, dpi);
    }

    public static String resetDensity(Context ctx, int displayId) {
        Permissions.ensureWriteSecureSettings(ctx);
        String r = WindowManagerBridge.clearDensity(displayId);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.clearDensity(displayId);
    }

    public static String setRotation(Context ctx, int displayId, int degrees) {
        int idx = Math.max(0, Math.min(3, degrees / 90));
        Permissions.ensureWriteSecureSettings(ctx);
        String r = WindowManagerBridge.setRotation(displayId, idx);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.setRotation(displayId, idx);
    }

    public static String resetRotation(Context ctx, int displayId) {
        Permissions.ensureWriteSecureSettings(ctx);
        String r = WindowManagerBridge.clearRotation(displayId);
        if (r.startsWith("OK")) {
            return r;
        }
        return r + " | shizuku:" + ShizukuBridge.clearRotation(displayId);
    }

    /**
     * Switch the display's preferred mode (resolution + refresh). We pass the exact width/height/
     * refresh reported by getSupportedModes() and store it (storeMode=true) so it survives, then
     * read back the real active mode so the UI never claims success while 60Hz is still active.
     */
    public static String setModePref(Context ctx, int displayId, int modeId, int width, int height, float refresh) {
        String r = ShizukuBridge.setPreferredMode(displayId, modeId, width, height, refresh);
        // Read back the REAL active mode: never report success while the panel is still at 60Hz/1440p.
        DisplayRepository.Active after = DisplayRepository.active(ctx, displayId);
        boolean matches = Math.abs(after.width - width) <= 1
                && Math.abs(after.height - height) <= 1
                && Math.abs(after.refresh - refresh) <= 1.0f;
        String act = after.width + "x" + after.height + "@"
                + String.format(java.util.Locale.US, "%.0f", after.refresh);
        if (matches) {
            return "OK 已生效 → " + act;
        }
        return "ERR 未生效：物理显示 " + displayId + " 不能切到此模式（系统限制，当前 " + act + "）| 诊断:" + r;
    }

    public static String resetModePref(Context ctx, int displayId) {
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
                    return setModePref(ctx, displayId, modeId,
                            m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate());
                }
            }
            return "ERR mode " + modeId + " not found";
        } catch (Throwable t) {
            return "ERR " + t;
        }
    }
}
