// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.shizuku;

import android.content.Context;
import android.content.pm.PackageManager;

import dev.lumen.core.shell.Shell;

/**
 * Grants the app the signature-level WRITE_SECURE_SETTINGS permission once (via Shizuku shell
 * or root) AND verifies it with the real checkSelfPermission instead of trusting pm's exit code.
 * This is what actually makes in-process IWindowManager size / density / rotation changes work
 * on HyperOS (the "MoniTune" technique). See report P0-1 / P1-1.
 */
public final class Permissions {
    private static volatile boolean granted = false;
    private static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String CMD = "pm grant dev.lumen.screen " + PERM;

    private Permissions() {
    }

    /** Returns true only if the app currently holds the real runtime grant. */
    public static boolean isGranted(Context ctx) {
        try {
            return ctx.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static synchronized String ensureWriteSecureSettings(Context ctx) {
        if (ctx != null && isGranted(ctx)) {
            granted = true;
            return "grant:already";
        }
        if (granted && ctx == null) {
            return "grant:cached";
        }
        // Try to grant via Shizuku shell, then root. Shell already tries Shizuku first.
        String out;
        try {
            out = Shell.exec(CMD);
        } catch (Throwable t) {
            out = "ERR " + t;
        }
        boolean ok = isGranted(ctx);
        if (ok) {
            granted = true;
            return "grant:OK";
        }
        String detail = out == null ? "" : out.trim().replace("\n", " ");
        if (detail.length() > 120) {
            detail = detail.substring(0, 120);
        }
        return "grant:FAILED" + (detail.isEmpty() ? "（无输出）" : ": " + detail);
    }
}
