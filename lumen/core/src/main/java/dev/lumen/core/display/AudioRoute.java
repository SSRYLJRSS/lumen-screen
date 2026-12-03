// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import java.lang.reflect.Method;

/** Capability-honest audio output routing (F1). Best-effort via @SystemApi; returns guidance on failure. */
public final class AudioRoute {
    private AudioRoute() {
    }

    public static String toExternal(Context ctx) {
        return route(ctx, AudioDeviceInfo.TYPE_HDMI);
    }

    public static String toBuiltin(Context ctx) {
        return route(ctx, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
    }

    private static String route(Context ctx, int targetType) {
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
                        .newInstance(2 /* OUTPUT role */, targetType, target.getAddress());
            } catch (Throwable t) {
                attrs = ada.getConstructor(int.class, int.class, String.class)
                        .newInstance(2, targetType, "");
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
            Method m = AudioManager.class.getMethod("setPreferredDeviceForStrategy", aps, ada);
            m.invoke(am, strategy, attrs);
            return "已请求音频输出 → " + target.getProductName();
        } catch (Throwable e) {
            return "应用内切换失败（需系统权限），请在「声音设置」手动选择输出：" + e.getClass().getSimpleName();
        }
    }
}
