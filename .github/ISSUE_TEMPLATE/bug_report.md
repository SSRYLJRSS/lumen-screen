---
name: Bug 报告
about: 报告功能异常（投屏/单应用/键鼠切换/显示参数）
title: "[Bug] "
labels: bug
---

## 环境
- 平板型号 / HyperOS 版本（`getprop ro.mi.os.version.name`）：
- 扩展坞型号（须 **DP Alt Mode**，非 DisplayLink）：
- 显示器 / 分辨率 / 刷新率：
- Shizuku 版本 / 是否 root：
- 鼠标类型（蓝牙型号 / 有线）：

## 复现步骤
1.
2.

## 期望 vs 实际

## 证据（关键）
- `dumpsys display | grep -E "displayId|mDisplayId|uniqueId"` 输出：
- logcat 关键片段（`adb logcat -d`）：
- 截图/录屏：

## 是否涉及指针消失 / 黑屏
<!-- 若涉及，注明是否已触发自动复位 restoreExternalInputToDefault() -->
