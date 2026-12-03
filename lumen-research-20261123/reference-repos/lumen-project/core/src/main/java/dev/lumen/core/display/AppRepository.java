// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lists launchable apps; used by F2 (launch a single app on the external display). */
public final class AppRepository {
    private AppRepository() {
    }

    public static final class App {
        public String label = "";
        public String pkg = "";
        public String cls = "";
    }

    public static List<App> installed(Context ctx) {
        List<App> out = new ArrayList<>();
        Intent i = new Intent(Intent.ACTION_MAIN, null);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = ctx.getPackageManager().queryIntentActivities(i, 0);
        for (ResolveInfo ri : ris) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null) {
                continue;
            }
            App a = new App();
            a.pkg = ai.packageName;
            a.cls = ai.name;
            a.label = String.valueOf(ri.loadLabel(ctx.getPackageManager()));
            out.add(a);
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }
}
