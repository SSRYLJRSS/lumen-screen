// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.shizuku;

import java.io.InputStream;
import java.lang.reflect.Method;

import dev.lumen.core.shell.RootShell;

/**
 * Grants the app the signature-level WRITE_SECURE_SETTINGS permission once, using root or
 * Shizuku's shell. This is required for display size / density / rotation changes to actually
 * take effect on HyperOS (the "MoniTune" technique).
 */
public final class Permissions {
    private static volatile boolean granted = false;
    private static final String CMD =
            "pm grant dev.lumen.screen android.permission.WRITE_SECURE_SETTINGS";

    private Permissions() {
    }

    public static synchronized String ensureWriteSecureSettings() {
        if (granted) {
            return "grant:cached";
        }
        // 1) root
        try {
            String r = RootShell.exec(CMD + " && echo __OK__");
            if (r != null && r.contains("__OK__")) {
                granted = true;
                return "grant:root:OK";
            }
            if (r != null && r.trim().length() > 0) {
                // pm may succeed silently; treat empty error text as success
                String low = r.toLowerCase();
                if (!low.contains("exception") && !low.contains("error") && !low.contains("denied")) {
                    granted = true;
                    return "grant:root:" + r.trim().replace("\n", " ");
                }
            }
        } catch (Throwable ignored) {
        }
        // 2) Shizuku shell process (reflective: newProcess may be hidden)
        try {
            String out = runViaShizuku(CMD + " && echo __OK__");
            if (out != null && out.contains("__OK__")) {
                granted = true;
                return "grant:shizuku:OK";
            }
            if (out != null && out.trim().length() > 0) {
                String low = out.toLowerCase();
                if (!low.contains("exception") && !low.contains("error") && !low.contains("denied")) {
                    granted = true;
                    return "grant:shizuku:" + out.trim().replace("\n", " ");
                }
                return "grant:failed:" + out.trim().replace("\n", " ");
            }
        } catch (Throwable t) {
            return "grant:failed:" + t;
        }
        return "grant:failed:no output";
    }

    private static String runViaShizuku(String sh) throws Exception {
        Class<?> sc = Class.forName("rikka.shizuku.Shizuku");
        Method np = null;
        for (Method m : sc.getDeclaredMethods()) {
            if (m.getName().equals("newProcess")
                    && m.getParameterTypes().length == 3) {
                np = m;
                break;
            }
        }
        if (np == null) {
            throw new NoSuchMethodException("newProcess");
        }
        np.setAccessible(true);
        Object o = np.invoke(null, (Object) new String[]{"sh", "-c", sh}, null, null);
        Process p = (Process) o;
        String out = readAll(p.getInputStream());
        p.waitFor();
        return out;
    }

    private static String readAll(InputStream in) {
        try {
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0) {
                sb.append(new String(buf, 0, n));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
