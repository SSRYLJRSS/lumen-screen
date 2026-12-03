#!/usr/bin/env bash
# Lumen / 4K virtual display capability probe (PC-side, requires adb device)
# Usage: bash capability-probe.sh > capability-report.txt
set -u
ADB="${ADB:-adb}"
echo "===== Lumen capability probe $(date -Iseconds) ====="
echo "--- device"
"$ADB" shell getprop ro.product.manufacturer
"$ADB" shell getprop ro.product.model
"$ADB" shell getprop ro.build.version.release
"$ADB" shell getprop ro.build.version.sdk
"$ADB" shell getprop ro.mi.os.version.name 2>/dev/null || true
"$ADB" shell getprop ro.mi.os.version.incremental 2>/dev/null || true
echo "--- SurfaceFlinger virtual display limit"
"$ADB" shell getprop ro.surface_flinger.max_virtual_display_dimension
"$ADB" shell dumpsys SurfaceFlinger --help 2>/dev/null | grep -o 'MAX_VIRT_DISPLAY_DIM=[0-9]*' | head -1
echo "--- display size/density"
"$ADB" shell wm size
"$ADB" shell wm density
echo "--- display modes / displays"
"$ADB" shell dumpsys display > /tmp/lumen-dumpsys-display.txt
grep -E 'DisplayInfo\{|mDisplayId=|real [0-9]+ x [0-9]+|modeId|refreshRate|supportedModes|canHostTasks|FLAG_' /tmp/lumen-dumpsys-display.txt | head -120
echo "--- refresh settings"
"$ADB" shell settings get secure user_refresh_rate
"$ADB" shell settings get secure miui_refresh_rate
echo "--- media codecs (may vary by build)"
"$ADB" shell dumpsys media.codec 2>/dev/null | head -80 || true
echo "--- wifi features"
"$ADB" shell pm list features | grep -iE 'wifi|p2p|wifi_display|hdr' || true
echo "--- input devices"
"$ADB" shell dumpsys input | grep -E 'Device [0-9]+:|AssociatedDisplayUniqueIdByDescriptor|IsExternal|Sources:' | head -80
echo "--- Shizuku package/permission hints"
"$ADB" shell dumpsys package com.android.shell 2>/dev/null | grep -E 'ADD_TRUSTED|ADD_ALWAYS|MODIFY_USER_PREFERRED|ADD_MIRROR' || true
echo "===== done ====="
