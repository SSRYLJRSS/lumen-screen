// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import dev.lumen.core.shell.RootShell;

/**
 * Launches an activity on a specific display. Prefers the public ActivityOptions.setLaunchDisplayId
 * path (no root needed, honours HyperOS task mirroring rules); falls back to root `am start --display`.
 * See report P1-14.
 */
public final class LaunchOnDisplay {
    private LaunchOnDisplay() {
    }

    /** Root-only path (kept for fallback / compatibility). */
    public static String launch(int displayId, String pkg, String cls) {
        return RootShell.exec(
                "am start --display " + displayId + " --user 0 -n " + pkg + "/" + cls);
    }

    /** Preferred path: launch via ActivityOptions.setLaunchDisplayId, then root fallback. */
    public static String launch(Context ctx, int displayId, String pkg, String cls) {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(pkg, cls));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ActivityOptions o = ActivityOptions.makeBasic();
            o.setLaunchDisplayId(displayId);
            ctx.startActivity(i, o.toBundle());
            return "OK ActivityOptions 启动到显示 " + displayId + "（" + pkg + "）";
        } catch (Throwable t) {
            String r = launch(displayId, pkg, cls);
            return "app 失败:" + t.getClass().getSimpleName() + " | root:" + r;
        }
    }
}
