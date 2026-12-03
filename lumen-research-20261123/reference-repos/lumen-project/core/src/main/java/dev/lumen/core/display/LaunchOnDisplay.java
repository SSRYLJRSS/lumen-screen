// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import dev.lumen.core.shell.RootShell;

/** Launches an activity on a specific display via root (`am start --display`). */
public final class LaunchOnDisplay {
    private LaunchOnDisplay() {
    }

    public static String launch(int displayId, String pkg, String cls) {
        return RootShell.exec(
                "am start --display " + displayId + " --user 0 -n " + pkg + "/" + cls);
    }
}
