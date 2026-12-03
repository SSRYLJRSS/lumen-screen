# Lumen 目标设备本地基线（Xiaomi Pad 6 Pro / HyperOS 4.0 / Android 17）

> 采集时间：2026-11-23（Asia/Shanghai）
> 采集方式：`mcp__phone__android_shell`（Shizuku，root 通道）＋ `dumpsys` / `cmd display` / `getprop` / `/proc`；原始文件见 `device/`。
> 目的：给 PC 端开发提供真实设备参数、能力边界和已验证的 HyperOS 行为，避免在错误前提上写代码。

## 1. 硬件与系统

| 项 | 值 |
|---|---|
| 设备名称 | Xiaomi Pad 6 Pro（`persist.sys.device_name`） |
| 型号 / 平台 | `23046RP50C` / `liuqin` / `taro`（SoC `SM8475`，Qualcomm） |
| CPU / ABI | 8 核 arm64-v8a（`/proc/cpuinfo` 8 个 processor，Features 含 `i8mm`/`bti`） |
| 内存 / Swap | MemTotal 11,795,796 kB（约 12 GB）；SwapTotal 12,582,908 kB（约 12 GB） |
| 系统 | **Android 17 / SDK 37**，`ro.build.version.release=17`，`ro.build.version.codename=REL` |
| 澎湃版本 | `ro.mi.os.version.name=OS4.0`，`ro.mi.os.version.code=4`，`ro.mi.os.version.incremental=OS4.0.5.27.XMYCNXM` |
| Build | `CP2A.260605.016`，fingerprint `Xiaomi/liuqin/liuqin:17/CP2A.260605.016/OS4.0.5.27.XMYCNXM:user/release-keys` |
| 安全补丁 | `2026-10-01` |
| 首次 API | `ro.product.first_api_level=33`（出厂 Android 13，后升级到 Android 17 基座） |
| 厂商层 | `ro.vendor.build.version.release=12` / `ro.vendor.build.version.sdk=31`（与 `ro.build.version.*` 不一致，属于 vendor 分区伪装值，**不要用来判断 API**） |
| GPU / 图形 | `ro.hardware.vulkan=adreno`，`ro.opengles.version=196610`（OpenGL ES 3.2） |
| 屏幕密度 | `ro.sf.lcd_density=360` |
| 录像帧率上限 | `ro.media.recorder-max-base-layer-fps=60`（MediaProjection/录屏链路上限 60fps） |
| DP | `ro.boot.dp=0x20`；当前 `card0-DP-1` 为 `disconnected`（外接显示器当前未连接） |
| Root | Magisk 存在；`/debug_ramdisk/su` 是有效 su；`su 2000` 得到 `uid=2000(shell) context=u:r:magisk:s0` |
| Shizuku | 运行中；Lumen 已获得 `moe.shizuku.manager.permission.API_V23`；`mcp__phone__android_shell` 的 Shizuku 后端以 **uid=0 / magisk context** 执行，但 `cmd display`/`wm`/`dumpsys SurfaceFlinger` 需 `su 2000` 的 shell context 才能成功 |

构建信息（来自 `device/getprop.txt`、`device/system-build.prop`、`device/vendor-build.prop`）：

```text
ro.build.version.release=17
ro.build.version.sdk=37
ro.build.fingerprint=Xiaomi/liuqin/liuqin:17/CP2A.260605.016/OS4.0.5.27.XMYCNXM:user/release-keys
ro.mi.os.version.name=OS4.0
ro.mi.os.version.code=4
ro.product.model=23046RP50C
ro.board.platform=taro
ro.soc.model=SM8475
ro.sf.lcd_density=360
ro.media.recorder-max-base-layer-fps=60
ro.boot.dp=0x20
ro.vendor.build.version.release=12   # 不要用这个判断 Android 版本
```

## 2. 显示子系统

### 2.1 内置屏（display 0）

- 名称：`内置屏幕`；`uniqueId=local:4630947200012256898`；`type=INTERNAL`；`displayId=0`；`layerStack=0`。
- 物理面板：**1800 × 2880**（纵向 native）；当前系统旋转 `rotation=1`（ROTATION_90），所以逻辑 app 尺寸为 **2880 × 1800**。
- 当前 active mode：`Mode ID 4, 1800×2880, 60.00 Hz`（`cmd display get-active-mode 0`）；`get-active-display-mode-at-start 0` 为 `1800 2880 144.00002`；`defaultMode=2`（144Hz）。
- 密度：`density 360`（`308.918 x 309.049 dpi`）；`DisplayMetrics density=2.25`。
- HDR：`supportedHdrTypes=[1,2,3,4]`，即 DOLBY_VISION、HDR10、HLG、HDR10+；`mMaxLuminance=420.0`；wide color 支持（`DisplayColorSetting` 有 P3 相关；SurfaceFlinger `Wide-Color information: Device supports wide color: 1`）。
- 刷新率相关系统设置：`settings get secure user_refresh_rate=144`、`miui_refresh_rate=144`、`plugin_refresh_rate=-1`。

**支持模式（7 个，全部为 1800×2880）**：

| modeId | 分辨率 | 刷新率 |
|---:|---|---:|
| 1 | 1800×2880 | 120.00 Hz |
| 2 | 1800×2880 | 144.00 Hz |
| 3 | 1800×2880 | 90.00 Hz |
| 4 | 1800×2880 | 60.00 Hz |
| 5 | 1800×2880 | 50.00 Hz |
| 6 | 1800×2880 | 48.00 Hz |
| 7 | 1800×2880 | 30.00 Hz |

> 实测注意：上面 7 个是 `getSupportedModes()` 的完整列表；Lumen 详情页截图中“当前：1800×2880 @ 120Hz”是 **Lumen 读到的 `Display.getMode()` 值**，而系统 `cmd display get-active-mode 0` 是 **60Hz（Mode 4）**，两者不一致。见 `device/display-commands-*.txt` 和截图记录。

### 2.2 外接显示器（历史连接：Mi Monitor，display 2）

- 名称：`Mi Monitor`；`uniqueId=local:4639175559211316228`；`type=EXTERNAL`；`displayId=2`；`FLAG_PRESENTATION` / `FLAG_TRUSTED`；`canHostTasks=true`。
- 连接方式：USB-C DP Alt Mode → 扩展坞 → HDMI；`/sys/class/drm/card0-DP-1/status` 历史为 `connected`，当前为 `disconnected`；HWC display port 4。
- 物理 native：**2560 × 1440 @ 60Hz**（mode 341）。
- 支持 30 个模式，摘要：
  - **3840×2160**：30 / 25 / 24 Hz（无 4K60）
  - **2560×1440**：60 Hz（native）
  - **1920×1080**：120 / 100 / 60 / 50 / 30 / 25 / 24 Hz
  - 1680×1050@60、1600×900@60、1280×1024@75/60、1440×900@60、1280×800@60、1152×864@75、1280×720@60、1024×768@75/70/60、800×600@75/72/60/56、720×576@50、720×480@60、640×480@67/60
- 外接屏 `DisplayInfo` 的 `density` 历史值为 100 dpi；Lumen 用 `createDisplayContext(d)` 得到的 density 可能为 0 或异常（需在外接时复测）。
- 结论：**4K 最高 30Hz 是 DP 链路/显示器 EDID 的上限，不是 Lumen 软件能突破的**；要 60Hz 只能用 2560×1440 或 1080p120 等模式。

### 2.3 虚拟显示器（已证实可创建）

在历史 `dumpsys display`（`device/zhenduan-external-monitor.txt`）中存在：

```text
DisplayInfo{"受管理的虚拟显示器", displayId 14, ... real 2560 x 1440,
  mode 379, renderFrameRate 60.0, type VIRTUAL,
  uniqueId "virtual:com.android.shell,0,受管理的虚拟显示器,2",
  density 330, layerStack 14, owner com.android.shell (uid 0),
  canHostTasks true}
supportedModes [{id=379, width=2560, height=1440, fps=60.0}]
```

这证明 **HyperOS 4 / Android 17 上可以通过 Shizuku（shell uid）用 `IDisplayManager.createVirtualDisplay` 创建可承载 App 的虚拟屏**（该显示由 `android-display-extend` / `android-display-mirror` 类实现创建，名称“受管理的虚拟显示器”即 managed virtual display）。
关键限制：

- `dumpsys SurfaceFlinger --help` 的 build config：`MAX_VIRT_DISPLAY_DIM=4096` → 虚拟屏单边最大 4096px。
- Android 17 上 **绑定 MediaProjection 的虚拟屏是 mirror-only，不能 host tasks**；要承载 App，必须用 `projection=null` + `packageName="com.android.shell"` 的 trusted/own-content display（见参考实现 `android-display-mirror/job/CreateVirtualDisplay.java`）。

## 3. 输入子系统

当前 `dumpsys input` 有 16 个输入设备（含触摸/电源键/USB 音频 jack 等）。其中：

| 设备 | 关键属性 | 关联 |
|---|---|---|
| `Xiaomi Smart Pen Keyboard` | `IsExternal: true`, `Sources: KEYBOARD`, `Descriptor` 存在 | `AssociatedDisplayUniqueIdByDescriptor: local:4639175559211316228`（外接 Mi Monitor 的 uniqueId，**当前显示器已断开，但关联仍残留**） |
| `Xiaomi Mouse` / `Xiaomi Keyboard` / `Xiaomi Touch` | 内置/外设触摸/键鼠 | `<none>` |
| `uinput-fpc` | 指纹 | `<none>` |

> 这是 F3 输入路由的真实坑：HyperOS 会**持久保留** `AssociatedDisplayUniqueIdByDescriptor`。外接屏拔掉后，蓝牙键盘仍可能被关联到已不存在的 `local:463917...`，导致键鼠“消失”或投到不可见屏。修复必须在启动/显示移除（`DisplayManager.DisplayListener.onDisplayRemoved`）时把 external 设备重新关联到 `Display.DEFAULT_DISPLAY` 的 uniqueId，不能只移除 association。

## 4. 音频

- 当前无 HDMI/DP 音频 sink（显示器未连接）；`dumpsys audio` 里只有内置 speaker 以及历史 USB 设备 `USB-Audio - REDMI 电脑音箱 2 Pro`（多次 connect/disconnect）。
- 音频策略：`STRATEGY_MEDIA` 等策略存在；`AudioRoute` 调用的 `AudioProductStrategy.setPreferredDeviceForStrategy` 属于 `@SystemApi`，普通 App 缺少 `MODIFY_AUDIO_ROUTING`，即使 Shizuku 也可能被拒；Lumen 当前的 `AudioRoute` 不是可靠功能。
- 建议：M2 若需要“声音跟显示器走”，先做 **AudioManager 公共 API + `setCommunicationDevice`/`setPreferredDevice`** 的可行性验证；HDMI/DP 音频路由最终由 HAL/Policy 决定，普通 App 无法强制。

## 5. 编解码与投屏能力

来自 `device/media/media_codecs_cape.xml`、`media_codecs_performance_cape.xml`：

| 编码器 | 类型 | 最大尺寸 | 性能点（声明） | 实测帧率（performance XML） |
|---|---|---|---:|---:|
| `c2.qti.avc.encoder` | video/avc (H.264) | 4096×2176 | 4096×2304@30、3840×2160@60、1920×1080@240、1280×720@480 | 1080p 67–148fps、720p 134–295fps、4K 17–38fps |
| `c2.qti.hevc.encoder` | video/hevc (H.265) | 4096×2176 | 4096×2304@30、3840×2160@60、1920×1080@240、1280×720@480 | 1080p 64–141fps、720p 133–293fps、4K 17–38fps |
| `c2.qti.hevc.encoder.cq` | video/hevc (CQ) | 512×512 | 512×512@2025 | 仅适合小图/缩略图 |
| `c2.android.av1.encoder` | video/av01 (软件) | — | 320×240、720×480、1280×720 | 720p 20–35fps（软件，慢） |

- 硬件 H.264/HEVC 都支持到 4096×2176；HEVC 的 4K 性能点写 60，但实测仅 17–38fps，**4K60 编码不要按满帧承诺**。
- 没有硬件 AV1 编码器；AV1 只有软件编码（720p 20–35fps）。
- 解码：avc/hevc/vp9 有硬件解码（含 low_latency/secure），适合本地播放/投屏解码；具体见 `media_codecs_cape.xml`。
- **MediaProjection 采集上限 60fps**（`ro.media.recorder-max-base-layer-fps=60`），所以即使虚拟屏 120/144Hz，镜像到 PC/外接屏通常只能 60fps；若要高刷，必须走应用内渲染/游戏直出，不要经过 MediaProjection。

## 6. 无线能力

- Wi-Fi 特性（`dumpsys wifi`）：`WIFI_FEATURE_P2P`、`WIFI_FEATURE_WFD_R2`、`WIFI_FEATURE_AP_STA`、`WIFI_FEATURE_AWARE`、`WIFI_FEATURE_LOW_LATENCY`、`WIFI_FEATURE_MLO` 等；`p2p0` 接口存在；`init.svc.wifidisplayhalservice=running`。
- 但 `dumpsys media_router` 只看到 `com.google.android.gms/.cast.media.CastRemoteDisplayProviderService`（Google Cast）与系统 `SystemMediaRoute2Provider`，**没有暴露 Wi-Fi Display / Miracast 的 MediaRoute2 provider**；`settings global wifi_display_on` 需单独确认（当前系统 UI 未提供明显入口）。
- 结论：硬件/驱动具备 Miracast/P2P 能力，但 HyperOS 的 MediaRouter/系统 UI 未把 Wi-Fi Display sink 暴露出来；自己实现 Miracast sink 成本高，推荐用 **android-display-mirror 的 AirPlay/Moonlight(Sunshine) 路径**，或自建 scrcpy/WebRTC over TCP。

## 7. Lumen 安装与权限现状

`dumpsys package dev.lumen.screen`（安装于 2026-11-08 09:27:50，versionCode 19 / 0.19.0-m1，DEBUGGABLE）：

声明/请求的权限只有：

```text
android.permission.POST_NOTIFICATIONS
android.permission.SYSTEM_ALERT_WINDOW
android.permission.FOREGROUND_SERVICE
android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION
moe.shizuku.manager.permission.API_V23   (granted=true)
```

**没有 `android.permission.WRITE_SECURE_SETTINGS`**。对比同机 `io.github.jqssun.displayextend` 0.0.28：

```text
android.permission.WRITE_SECURE_SETTINGS: granted=true
```

这解释了 Lumen 日志中的自相矛盾：

```text
grant:root:OK | app:ERR setForcedDisplayDensityForUser SecurityException:
Access denied, requires: android.permission.WRITE_SECURE_SETTINGS | shizuku:OK ...
```

- `pm grant` 对未在 manifest 声明的权限不会真正授予；`grant:root:OK` 只是 `pm` 命令退出 0 的假成功。
- `app:ERR` 是应用进程 `IWindowManager` 调用被拒；`shizuku:OK` 是 shell binder 调用返回成功。
- 因此“每次报错”不是 Shizuku 失败，而是 **应用进程路径必然失败 + 日志把 ERR 显示给用户**。

## 8. 关键原始证据索引

| 文件 | 内容 |
|---|---|
| `device/getprop.txt` | 全量 getprop（121 KB） |
| `device/system-build.prop` / `vendor-build.prop` | system/vendor build.prop 原文 |
| `device/dumpsys-display.txt` | 当前（无外接）完整 `dumpsys display`，含 DisplayModeDirector、DisplayInfo |
| `device/zhenduan-external-monitor.txt` | 历史有 Mi Monitor + 虚拟屏 14 的 `dumpsys display` 快照 |
| `device/dumpsys-input.txt` | 输入设备与 `AssociatedDisplayUniqueIdByDescriptor` |
| `device/dumpsys-audio.txt` | 音频设备/策略/路由事件 |
| `device/dumpsys-media-router.txt` | MediaRouter provider（仅 Cast） |
| `device/package-compare.txt` | Lumen vs Extend 权限对比 |
| `device/display-commands-root.txt` | `cmd display help`（root 通道帮助文本；实际命令需 shell context，见正文） |
| `device/media/media_codecs*.xml` | 编解码能力与性能点 |
| `device/sf-summary.txt` | SurfaceFlinger build config（`MAX_VIRT_DISPLAY_DIM=4096`） |
| `device/sysinfo.txt` | 内存/CPU |

> 复现提示：`mcp__phone__android_shell` 的 root 通道（uid=0, `u:r:magisk:s0`）执行 `cmd display`/`wm`/`dumpsys SurfaceFlinger` 会报 `Failed transaction (2147483646)`；请用 `/debug_ramdisk/su 2000 -c '...'`（shell context）执行系统命令。`su 2000` 的 stdout 重定向到 `/sdcard` 时实测也会触发同一限制，必要时直接读返回值再落盘。
