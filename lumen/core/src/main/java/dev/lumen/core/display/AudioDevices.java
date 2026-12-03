// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.display;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import java.util.ArrayList;
import java.util.List;

/** Lists audio output devices (for F1 audio awareness). Routing to HDMI is usually automatic. */
public final class AudioDevices {
    private AudioDevices() {
    }

    public static List<String> outputs(Context ctx) {
        List<String> out = new ArrayList<>();
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return out;
        }
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                out.add(typeName(d.getType()) + " | " + d.getProductName() + " | id=" + d.getId());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String typeName(int t) {
        switch (t) {
            case AudioDeviceInfo.TYPE_HDMI:
                return "HDMI";
            case AudioDeviceInfo.TYPE_USB_DEVICE:
                return "USB";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
                return "内置扬声器";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                return "蓝牙A2DP";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                return "有线耳机";
            default:
                return "type" + t;
        }
    }
}
