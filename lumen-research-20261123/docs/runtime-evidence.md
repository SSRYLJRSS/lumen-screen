# Lumen + HyperOS 4 真机运行证据（2026-11-23）

> 本文件只记录本机实测，不重复静态审计。原始日志/命令输出见 `device/`。

## 1. “每次报错”的直接证据：假授权 + 应用进程 SecurityException

在 Lumen 内置屏详情页把 DPI 设为当前值 360（避免真的改变显示），点“应用 DPI”。Lumen 的“日志”页显示（复制全文）：

```text
ERR clearForcedDisplayDensityForUser SecurityException: Access denied, requires: android.permission.WRITE_SECURE_SETTINGS | shizuku:OK clearForcedDisplayDensityForUser
```

解释：

- `app:ERR ... SecurityException`：应用进程调用 `IWindowManager.setForcedDisplayDensityForUser` 被系统拒绝，缺少 `WRITE_SECURE_SETTINGS`。
- `shizuku:OK ...`：同一个调用通过 Shizuku（shell binder）成功；说明 **Shizuku 本身没问题**。
- 触发顺序在 `core/.../DisplayConfig.java:45-52`：先 `WindowManagerBridge`（应用进程）→ 失败 → `ShizukuBridge`（shell）→ 成功；但 `setDensity` 返回串把 `app:ERR` 也拼进去，`runCmd` 原样显示/Toast。
- `Permissions.ensureWriteSecureSettings()` 先打印 `grant:root:OK`：`pm grant` 对未声明的权限不会真正授予，但命令退出 0，被当成成功并 `granted=true` 缓存，于是每次操作都重复“假成功 → app 失败 → shell 成功”。

对比 `dumpsys package`：

```text
# Lumen 0.19.0-m1（已安装）
requested permissions:
  android.permission.POST_NOTIFICATIONS
  android.permission.SYSTEM_ALERT_WINDOW
  android.permission.FOREGROUND_SERVICE
  android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION
  moe.shizuku.manager.permission.API_V23: granted=true
# 没有 WRITE_SECURE_SETTINGS

# Extend 0.0.28（同机参考）
android.permission.WRITE_SECURE_SETTINGS: granted=true
```

结论：**“每次报错”不是 Shizuku 授权问题，而是 Manifest 缺 `WRITE_SECURE_SETTINGS` + 日志策略把可恢复的 fallback 错误显示给用户。**

## 2. “分辨率/刷新率改不了”的真机表现

### 2.1 `cmd display` 的用户偏好 vs 实际 active mode

测试命令（必须用 shell context）：

```bash
/debug_ramdisk/su 2000 -c 'cmd display set-user-preferred-display-mode 1800 2880 144.00002 0 true'
/debug_ramdisk/su 2000 -c 'cmd display get-user-preferred-display-mode 0'
/debug_ramdisk/su 2000 -c 'cmd display get-active-mode 0'
```

结果：

```text
# set 返回 rc=0
User preferred display mode: 1800 2880 144.00002
Active mode for display 0:
  Mode ID: 4, Resolution: 1800x2880, Refresh Rate: 60.00 Hz
```

即使 `set-match-content-frame-rate-pref` 设为 2，active 仍是 Mode 4/60Hz；`power-reset 0` 后仍是 60Hz；`clear-user-preferred-display-mode` 能清掉偏好（回到 `-1 -1 0.0`）。
`get-active-display-mode-at-start 0` 为 `1800 2880 144.00002`，`defaultMode=2`（144Hz），`mDisplayModeSpecs baseModeId=2`，但当前 active 是 60。说明 **HyperOS 的 DisplayModeDirector/省电/动态刷新策略把实际 active mode 压在 60，`setUserPreferredDisplayMode` 只写了 user preference，不能强制 active mode**。这与 Lumen CHANGELOG v0.18 的“setUserPreferredDisplayMode 不生效”一致，但原因是“偏好≠active”，不是单纯的 Shizuku 通道失败。

### 2.2 Lumen UI 显示 120Hz，系统实际 60Hz

Lumen 概览/详情显示：

```text
内置屏 · 显示 0 · 内置屏幕 · 1800×2880 · 120Hz · 360dpi
刷新率 120 Hz
当前：1800×2880 @ 120Hz · 360dpi
```

同一时刻：

```text
$ cmd display get-active-mode 0
Mode ID: 4, Resolution: 1800x2880, Refresh Rate: 60.00 Hz
```

原因：`DisplayRepository.list()` 用 `d.getMode()` 的 `getPhysicalWidth()/getRefreshRate()` 当“当前分辨率/刷新率”；在 HyperOS 上 `Display.getMode()` 返回值与系统 active mode 不一致（本机为 120Hz vs 60Hz）。UI 应改为按 `displayId` 读 `cmd display get-active-mode`/`dumpsys display`，或至少同时显示“系统偏好/当前 active/最高支持”三个值。

### 2.3 外接显示器模式能力的边界

历史 `dumpsys display`（`device/zhenduan-external-monitor.txt`）显示 Mi Monitor（display 2）支持 30 个模式：

- 3840×2160 @ 30/25/24（**没有 4K60**）
- 2560×1440 @ 60（native）
- 1920×1080 @ 120/100/60/50/30/25/24
- 其余 1680×1050 / 1600×900 / 1280×1024 / 1440×900 / 1280×800 / 1152×864 / 1280×720 / 1024×768 / 800×600 / 720×576 / 720×480 / 640×480

因此“4K 只有 30Hz”是显示器 EDID/DP 链路限制；Lumen 应在 UI 标明“显示器支持模式”，不要承诺 4K60。外接屏模式切换是否受 HyperOS DMD 同样的限制，需要外接显示器时复测；内置屏实测 `setUserPreferred` 不改 active，外接屏可能不同。

## 3. 虚拟屏在 HyperOS 4 上确实可创建（同机历史证据）

历史 `dumpsys display` 中存在一个由 `com.android.shell` 拥有的虚拟屏：

```text
DisplayInfo{"受管理的虚拟显示器", displayId 14, ... real 2560 x 1440,
  mode 379, renderFrameRate 60.0, type VIRTUAL,
  uniqueId "virtual:com.android.shell,0,受管理的虚拟显示器,2",
  density 330, layerStack 14, owner com.android.shell (uid 0),
  canHostTasks true}
```

- 名称“受管理的虚拟显示器”是 Extend 的 managed virtual display；创建者是 `com.android.shell`，与 Shizuku 的 shell uid 一致。
- `canHostTasks=true`：该虚拟屏可以承载 App（不是 projection-backed mirror-only）。
- `MAX_VIRT_DISPLAY_DIM=4096`（SurfaceFlinger build config）：单边最大 4096px。

参考实现：`android-display-mirror/job/CreateVirtualDisplay.java` / `android-display-extend/job/CreateVirtualDisplay.java`，使用 `VirtualDisplayConfig.Builder(...).setSurface(surface).setFlags(...).build()` + `IDisplayManager.createVirtualDisplay(config, callback, projection=null, "com.android.shell")`。Android 17 上 **绑定 MediaProjection 的虚拟屏只能 mirror，不能 host App**；要“虚拟屏跑 App”，必须 projection=null + trusted/own-content display。

## 4. 输入关联残留证据

`dumpsys input` 当前（外接显示器已断开）仍显示：

```text
Device 79: Xiaomi Smart Pen Keyboard
  IsExternal: true
  Sources: KEYBOARD
  AssociatedDisplayUniqueIdByDescriptor: local:4639175559211316228
```

`local:4639175559211316228` 是历史 Mi Monitor（display 2）的 uniqueId。也就是说：**HyperOS 保留跨显示器输入关联**。Lumen 的 `InputRouter.restoreAll` 必须在启动、`onDisplayRemoved`、以及悬浮球长按时把 external 设备重新关联到 `Display.DEFAULT_DISPLAY` 的 uniqueId；只 `removeUniqueIdAssociationByDescriptor` 不够。

## 5. 输入命令通道的 SELinux 细节

- `mcp__phone__android_shell` 以 uid=0 / `u:r:magisk:s0` 执行；`cmd display help` 能打印（本地命令帮助），但 `cmd display get-displays` / `get-supported-modes` / `get-active-mode` 返回 `cmd: Failure calling service display: Failed transaction (2147483646)`。
- `/debug_ramdisk/su 2000 -c 'cmd display get-active-mode 0'` 返回正常结果（`uid=2000(shell) context=u:r:magisk:s0`）。
- 结论：在 HyperOS 4 上，**系统显示命令要用 shell uid 2000 的 binder 调用**；root/magisk context 的 SELinux 不能直接调 display service。Lumen 的 Shizuku 是 shell uid，因此 `ShizukuBridge` 本身能调通；问题在权限和 API 语义。

## 6. MediaProjection 静态契约

`MirrorService.kt:38-58` 在 `getMediaProjection` 后直接 `Presentation` → `createVirtualDisplay`，**没有 `MediaProjection.registerCallback(...)`**。Android 14+/targetSdk 37 要求先注册 callback（`MediaProjection.Callback.onStop`），参考实现 `android-display-mirror/ProjectionService.java:70-85`、`android-display-extend` 均先注册再创建虚拟屏。缺失时每次 `surfaceCreated` 创建虚拟屏会抛 `IllegalStateException`（具体异常文本以 AOSP 为准），与用户“虽然能投屏，但每次都要报错”吻合。

## 7. 可复现测试步骤

1. 安装 Lumen 0.19.0-m1，授权 Shizuku；打开“设置”确认 root/Shizuku 正常。
2. 打开内置屏详情，点 DPI 360 的“应用 DPI”；8 秒内切到“日志”，复制：应看到 `grant:root:OK | app:ERR ... SecurityException ... | shizuku:OK ...`。
3. 在详情页点任一模式（如 144Hz），立刻执行 `cmd display get-user-preferred-display-mode 0` 与 `get-active-mode 0`：偏好变为 144，active 仍 60。
4. 观察概览/详情“当前刷新率”与 `get-active-mode` 不一致（120 vs 60）。
5. 外接 Mi Monitor 后重复步骤 3，并记录 `dumpsys display` 的 `DisplayDeviceInfo` 与 `DisplayInfo`。
