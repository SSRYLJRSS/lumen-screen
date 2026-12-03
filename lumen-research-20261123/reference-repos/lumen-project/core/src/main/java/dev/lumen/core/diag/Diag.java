// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.diag;

import dev.lumen.core.shell.RootShell;

/** Root-based diagnostics used to gather G3 real-machine evidence inside the app. */
public final class Diag {
    private Diag() {
    }

    public static String display() {
        return RootShell.exec(
                "dumpsys display | grep -iE 'canHostTasks|type EXTERNAL|type INTERNAL|mDisplayId=' | head -n 40");
    }

    public static String input() {
        return RootShell.exec(
                "dumpsys input | grep -iE 'association|uniqueId|descriptor' | head -n 80");
    }

    public static String audio() {
        return RootShell.exec(
                "dumpsys audio | grep -iE 'Devices|HDMI|Speaker|Active|product strategy' | head -n 40");
    }

    public static String bundle() {
        return "== display ==\n" + display() + "\n== input ==\n" + input() + "\n== audio ==\n" + audio();
    }
}
