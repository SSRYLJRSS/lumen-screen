// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.input;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.input.IInputManager;
import android.view.Display;
import android.view.InputDevice;

import java.lang.reflect.Method;

import dev.lumen.core.shizuku.ShizukuBridge;
import dev.lumen.core.shell.RootShell;

/**
 * F3 input routing: bind external (Bluetooth / wired) input devices to a target display's
 * uniqueId via Shizuku, and restore them to the tablet's default display.
 *
 * Uses IInputManager.addUniqueIdAssociationByDescriptor — the only path that works for a
 * Bluetooth mouse (it has no input port). Runtime requires Shizuku permission.
 */
public final class InputRouter {
    private InputRouter() {
    }

    public static String bindAllExternalToDisplay(Context ctx, int displayId) {
        StringBuilder log = new StringBuilder();
        try {
            IInputManager im = ShizukuBridge.inputManager();
            String uid = uniqueIdOf(ctx, displayId);
            log.append("target displayId=").append(displayId).append(" uniqueId=").append(uid).append('\n');
            if (uid == null || uid.isEmpty()) {
                log.append("无法获取外接屏 uniqueId（隐藏 API 受限），跳过绑定");
                return log.toString();
            }
            for (int id : im.getInputDeviceIds()) {
                InputDevice dev = im.getInputDevice(id);
                if (dev == null || !dev.isExternal()) {
                    continue;
                }
                try {
                    im.removeUniqueIdAssociationByDescriptor(dev.getDescriptor());
                    im.addUniqueIdAssociationByDescriptor(dev.getDescriptor(), uid);
                    log.append("bound ").append(dev.getName()).append('\n');
                } catch (Throwable e) {
                    log.append("bind fail ").append(dev.getName()).append(": ").append(e.getMessage()).append('\n');
                }
            }
        } catch (Throwable e) {
            log.append("ERR ").append(e.toString());
        }
        return log.toString();
    }

    /**
     * Restore external devices to the tablet. On HyperOS merely removing the association does
     * NOT move the pointer back (it strands / keeps it on the external screen), so we explicitly
     * re-associate every external device to the internal display's uniqueId instead.
     */
    public static String restoreAll(Context ctx) {
        StringBuilder log = new StringBuilder();
        try {
            IInputManager im = ShizukuBridge.inputManager();
            String internalUid = uniqueIdOf(ctx, Display.DEFAULT_DISPLAY);
            log.append("restore→internal uniqueId=").append(internalUid).append('\n');
            for (int id : im.getInputDeviceIds()) {
                InputDevice dev = im.getInputDevice(id);
                if (dev == null || !dev.isExternal()) {
                    continue;
                }
                try {
                    im.removeUniqueIdAssociationByDescriptor(dev.getDescriptor());
                    if (internalUid != null && !internalUid.isEmpty()) {
                        im.addUniqueIdAssociationByDescriptor(dev.getDescriptor(), internalUid);
                    }
                    log.append("restored ").append(dev.getName()).append('\n');
                } catch (Throwable e) {
                    log.append("restore fail ").append(dev.getName()).append(": ").append(e.getMessage()).append('\n');
                }
            }
        } catch (Throwable e) {
            log.append("ERR ").append(e.toString());
        }
        return log.toString();
    }

    /** Lists external input devices (name | descriptor | id) via Shizuku, for F3 diagnostics. */
    public static String listExternalDevices() {
        StringBuilder sb = new StringBuilder();
        try {
            IInputManager im = ShizukuBridge.inputManager();
            for (int id : im.getInputDeviceIds()) {
                InputDevice dev = im.getInputDevice(id);
                if (dev == null || !dev.isExternal()) {
                    continue;
                }
                sb.append(dev.getName()).append(" | ").append(dev.getDescriptor())
                        .append(" | id=").append(id).append('\n');
            }
            if (sb.length() == 0) {
                sb.append("(无外接输入设备)");
            }
        } catch (Throwable e) {
            return "需 Shizuku 授权: " + e.getMessage();
        }
        return sb.toString();
    }

    /** Heuristic: true if any input device is currently associated to a non-internal display. */
    public static boolean isOnExternal(Context ctx) {
        try {
            String internal = uniqueIdOf(ctx, Display.DEFAULT_DISPLAY);
            String dump = RootShell.exec("dumpsys input");
            if (dump == null) {
                return false;
            }
            String key = "AssociatedDisplayUniqueIdByDescriptor:";
            for (String line : dump.split("\n")) {
                String t = line.trim();
                int idx = t.indexOf(key);
                if (idx < 0) {
                    continue;
                }
                String rest = t.substring(idx + key.length()).trim();
                if (rest.isEmpty()) {
                    continue;
                }
                boolean isInternal = internal != null && !internal.isEmpty() && rest.contains(internal);
                if (!isInternal) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String uniqueIdOf(Context ctx, int displayId) {
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm.getDisplay(displayId);
            if (d != null) {
                Method m = Display.class.getMethod("getUniqueId");
                Object v = m.invoke(d);
                if (v != null) {
                    String s = v.toString();
                    if (!s.isEmpty()) {
                        return s;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        // Fallback: some HyperOS builds block the hidden Display.getUniqueId(); read it from
        // dumpsys via root so F3 still works on a rooted device.
        try {
            String dump = RootShell.exec("dumpsys display");
            String uid = dev.lumen.core.util.DumpsysParser.parseUniqueId(dump, displayId);
            if (uid != null && !uid.isEmpty()) {
                return uid;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }
}
