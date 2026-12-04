// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import dev.lumen.core.shell.RootShell;

/**
 * Audio output routing (F1). The proper API setPreferredDeviceForStrategy() requires
 * MODIFY_AUDIO_ROUTING (system permission), which a normal app lacks — so we execute the call
 * in a root process (uid 0 bypasses the check) via {@link dev.lumen.core.audio.AudioCli} and
 * app_process. Falls back to an in-process best-effort call when root is unavailable.
 */
public final class AudioRoute {
    private AudioRoute() {
    }

    public static String toExternal(Context ctx) {
        return route(ctx, AudioDeviceInfo.TYPE_HDMI, "ext", "外接屏");
    }

    public static String toBuiltin(Context ctx) {
        return route(ctx, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "builtin", "平板扬声器");
    }

    private static String route(Context ctx, int targetType, String which, String label) {
        // 1) Root path (reliable): uid 0 bypasses MODIFY_AUDIO_ROUTING.
        try {
            String apk = ctx.getPackageCodePath();
            String out = RootShell.exec("CLASSPATH=" + apk + " app_process /system/bin dev.lumen.core.audio.AudioCli " + which);
            String s = out == null ? "" : out.trim();
            if (s.contains("OK")) {
                return "已切换音频输出 → " + label;
            }
            if (s.contains("NO_TARGET")) {
                return "未找到目标输出设备（" + label + "），请确认已连接";
            }
            // else: root attempted but failed; fall through to in-process attempt.
        } catch (Throwable ignored) {
        }
        // 2) In-process fallback (usually blocked by permission; returns guidance).
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return "无 AudioManager";
        }
        AudioDeviceInfo target = null;
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (d.getType() == targetType) {
                    target = d;
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        if (target == null) {
            return "未找到目标输出设备（type=" + targetType + "），请确认已接 HDMI";
        }
        try {
            Class<?> ada = Class.forName("android.media.AudioDeviceAttributes");
            Object attrs;
            try {
                attrs = ada.getConstructor(int.class, int.class, String.class)
                        .newInstance(2, targetType, target.getAddress());
            } catch (Throwable t) {
                attrs = ada.getConstructor(int.class, int.class, String.class).newInstance(2, targetType, "");
            }
            Class<?> aps = Class.forName("android.media.audiopolicy.AudioProductStrategy");
            java.util.List<?> strategies =
                    (java.util.List<?>) aps.getMethod("getAudioProductStrategies").invoke(null);
            if (strategies == null || strategies.isEmpty()) {
                return "该系统无 AudioProductStrategy，无法在应用内切换";
            }
            Object strategy = strategies.get(0);
            for (Object s : strategies) {
                try {
                    Object n = aps.getMethod("getName").invoke(s);
                    if (n != null && n.toString().toLowerCase().contains("media")) {
                        strategy = s;
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            java.lang.reflect.Method m = AudioManager.class.getMethod("setPreferredDeviceForStrategy", aps, ada);
            m.invoke(am, strategy, attrs);
            return "已请求音频输出 → " + target.getProductName();
        } catch (Throwable e) {
            return "音频切换失败（需 root 或系统权限）：" + e.getClass().getSimpleName();
        }
    }
}
