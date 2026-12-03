// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.shell;

import java.io.InputStream;
import java.lang.reflect.Method;

/**
 * Runs a shell command preferring a Shizuku shell process (shell uid 2000) and falling back to
 * root (su). Needed for reading active display mode / dumpsys without depending on a single path.
 */
public final class Shell {
    private Shell() {
    }

    public static String exec(String cmd) {
        String s = tryShizuku(cmd);
        if (s != null) {
            return s;
        }
        return RootShell.exec(cmd);
    }

    private static String tryShizuku(String cmd) {
        try {
            Class<?> sc = Class.forName("rikka.shizuku.Shizuku");
            if (!rikka.shizuku.Shizuku.pingBinder()) {
                return null;
            }
            Method np = null;
            for (Method m : sc.getDeclaredMethods()) {
                if (m.getName().equals("newProcess") && m.getParameterTypes().length == 3) {
                    np = m;
                    break;
                }
            }
            if (np == null) {
                return null;
            }
            np.setAccessible(true);
            Object o = np.invoke(null, (Object) new String[]{"sh", "-c", cmd}, null, null);
            if (!(o instanceof Process)) {
                return null;
            }
            Process p = (Process) o;
            String out = readAll(p.getInputStream());
            p.waitFor();
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String readAll(InputStream in) {
        try {
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[1024];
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
