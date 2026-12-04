// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.core.audio;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;

import java.lang.reflect.Method;

/**
 * Root-side audio routing (uid 0, launched via app_process). Applies HiddenApiBypass, builds a
 * Context through ActivityThread.systemMain (Looper prepared), enumerates all outputs, and calls
 * AudioManager.setPreferredDeviceForStrategy() for the media strategy — permitted for uid 0.
 *
 * "ext"     -> external sink: USB speaker/USB device first, else HDMI
 * "builtin" -> tablet built-in speaker
 * "status"  -> print current preferred device for the media strategy
 *
 * Result lines start with OK / NO_TARGET / ERR for AudioRoute to parse.
 */
public final class AudioCli {
    private AudioCli() {
    }

    public static void main(String[] args) {
        String which = args.length > 0 ? args[0] : "ext";
        try {
            Class<?> hab = Class.forName("org.lsposed.hiddenapibypass.HiddenApiBypass");
            hab.getMethod("addHiddenApiExemptions", String[].class).invoke(null, (Object) new String[]{"L"});
        } catch (Throwable ignored) {
        }
        try {
            Object ctx = systemContext();
            AudioManager am = (AudioManager) ctx.getClass().getMethod("getSystemService", String.class).invoke(ctx, "audio");
            if (am == null) { System.out.println("ERR no AudioManager"); return; }

            AudioDeviceInfo chosen = null, usb = null, hdmi = null, spk = null;
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) spk = d;
                if ((t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE
                        || t == AudioDeviceInfo.TYPE_USB_ACCESSORY) && usb == null) usb = d;
                if (t == AudioDeviceInfo.TYPE_HDMI && hdmi == null) hdmi = d;
            }

            Class<?> aps = Class.forName("android.media.audiopolicy.AudioProductStrategy");
            Class<?> ada = Class.forName("android.media.AudioDeviceAttributes");
            @SuppressWarnings("unchecked")
            java.util.List<Object> strategies = (java.util.List<Object>)
                    AudioManager.class.getMethod("getAudioProductStrategies").invoke(am);
            Object strategy = null;
            for (Object s : strategies) {
                try {
                    Object n = aps.getMethod("getName").invoke(s);
                    if (n != null && n.toString().toLowerCase().contains("media")) { strategy = s; break; }
                } catch (Throwable ignored) {
                }
            }
            if (strategy == null && !strategies.isEmpty()) strategy = strategies.get(0);
            if (strategy == null) { System.out.println("ERR no strategy"); return; }

            if ("status".equals(which)) {
                Object cur = AudioManager.class.getMethod("getPreferredDeviceForStrategy", aps).invoke(am, strategy);
                System.out.println("STATUS preferred=" + cur);
                return;
            }

            chosen = "builtin".equals(which) ? spk : (usb != null ? usb : hdmi);
            if (chosen == null) { System.out.println("NO_TARGET"); return; }
            Object attrs = ada.getConstructor(int.class, int.class, String.class)
                    .newInstance(2, chosen.getType(), chosen.getAddress());
            AudioManager.class.getMethod("setPreferredDeviceForStrategy", aps, ada).invoke(am, strategy, attrs);
            System.out.println("OK " + chosen.getProductName() + " t=" + chosen.getType());
        } catch (Throwable e) {
            Throwable c = e;
            while (c instanceof java.lang.reflect.InvocationTargetException && c.getCause() != null) c = c.getCause();
            System.out.println("ERR " + c);
        } finally {
            System.out.flush();
            try { Thread.sleep(60); } catch (Throwable ignored) { }
            System.exit(0);
        }
    }

    private static Object systemContext() throws Exception {
        try { android.os.Looper.prepare(); } catch (Throwable ignored) { }
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        return at.getMethod("getSystemContext").invoke(thread);
    }
}
