// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.shell;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Executes shell commands via su. Returns combined stdout/stderr text. */
public final class RootShell {
    private RootShell() {
    }

    public static String exec(String cmd) {
        StringBuilder sb = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            int n = 0;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
                if (++n > 2000) {
                    break;
                }
            }
            p.waitFor();
        } catch (Exception e) {
            sb.append("ERR: ").append(e.toString());
        }
        return sb.toString();
    }

    public static boolean hasRoot() {
        return exec("id").contains("uid=0");
    }
}
