# Lumen 诊断与 PC 端开发参考报告

> 生成时间：2026-11-23（Asia/Shanghai）
> 设备：Xiaomi Pad 6 Pro（`23046RP50C` / `liuqin` / `taro`）
> 系统：**HyperOS 4.0（OS4.0.5.27.XMYCNXM）/ Android 17 / SDK 37**
> 被测 Lumen：已安装 `dev.lumen.screen`，versionCode 19 / `0.19.0-m1`（DEBUGGABLE）
> 结论口径：源码静态审计 + 本机 `dumpsys`/`cmd` 实测 + 两个 GPL-3.0 参考实现交叉验证；未修改 Lumen 源码。

---

## 0. 先看结论

1. **“分辨率改不了”不是一个 bug，而是三层问题叠加**
   - **权限层**：Manifest 没有声明 `WRITE_SECURE_SETTINGS`，`pm grant` 是假成功；应用进程调用 `IWindowManager` 必抛 `SecurityException`（P0-1）。
   - **API 语义层**：`setForcedDisplaySize` 只改 Android 逻辑分辨率，不改 HDMI/DP 物理时序；`setUserPreferredDisplayMode` 只写“用户偏好”，HyperOS 4 内置屏实测 `get-active-mode` 仍是 60Hz（P0-2/P0-3）。
   - **UI 状态层**：Lumen 用 `Display.getMode()` 当“当前值”，本机返回 120Hz，系统实际 active 是 60Hz；操作后还不 `refresh()`，所以界面永远显示旧值（P1-2/P1-5）。
2. **“能投屏但每次报错”的根因是 `MirrorService` 没有 `MediaProjection.registerCallback()`**。Android 14+/targetSdk 37 上，`createVirtualDisplay()` 会抛 `IllegalStateException: Must register a callback before starting capture`；Lumen 的 `grant:root:OK | app:ERR ... | shizuku:OK` 只是把可恢复的 fallback 错误也显示出来（P0-4/P1-1）。
3. **“很多功能不适配澎湃 4”有真实系统原因**：Android 17 的 MediaProjection 单次 token / 前台服务类型、`ACCESS_LOCAL_NETWORK`、`DisplayModeDirector` 动态刷新、`canHostTasks` 规则都变了；但 Lumen 的多数失败仍是自身 API 用错，不能全甩给 HyperOS。
4. **本机可以在 HyperOS 4 上创建可承载 App 的虚拟屏**：历史 `dumpsys display` 里已有 `受管理的虚拟显示器`（displayId 14，2560×1440@60，`owner=com.android.shell`，`canHostTasks=true`）。做法是 **Shizuku `IDisplayManager.createVirtualDisplay(config, callback, projection=null, "com.android.shell")` + `VirtualDisplayConfig`**。参考实现可直接复用。
5. **外接 Mi Monitor 的 4K 最高只有 30Hz**（EDID/DP 链路限制），native 是 2560×1440@60；1080p 最高 120Hz。Lumen 不能通过软件把 4K30 变成 4K60。
6. **无线能力硬件有、系统入口不完整**：Wi-Fi 特性含 P2P/WFD_R2/MLO/LOW_LATENCY，`wifidisplayhalservice` 在跑；但 `dumpsys media_router` 只有 Google Cast provider，没有暴露 Wi-Fi Display provider。短期最省事是集成 `android-display-mirror`（AirPlay 2/1 + Moonlight/Sunshine + DisplayLink），中期自研 scrcpy 兼容协议。
7. **优先级**：先修 P0-1/P0-4（让现有 F1 不报错）→ P0-2/P0-3/P1-2/P1-5（让数值可验证）→ P1 输入路由 → M4 虚拟屏 → M5 无线。

---

## 1. 用户症状 → 根因对照

| 症状 | 直接根因 | 关键代码/证据 |
|---|---|---|
| 分辨率改不了 | 应用进程没有 `WRITE_SECURE_SETTINGS`；`setForcedDisplaySize` 只改逻辑尺寸；模式切走 `setUserPreferredDisplayMode` 只写偏好；UI 读 `Display.getMode()` 不是 active | `AndroidManifest.xml:4-8`、`Permissions.java:19-20`、`DisplayConfig.java:26-34/83-90`、`ShizukuBridge.java:177-200`、`DisplayRepository.java:70-78` |
| 刷新率改不了 | HyperOS `DisplayModeDirector` 决定 active mode；本机实测 set 144Hz 后 `get-active-mode` 仍 60Hz；Lumen 不读回 active | `runtime-evidence.md` §2.1；`dumpsys display` 的 `mDisplayModeSpecs baseModeId=2` + `mUserPreferredModeId=-1` |
| 自定义分辨率不生效 | `setForcedDisplaySize` 是 WindowManager 逻辑覆盖，不向 HDMI 发新时序；物理模式只能在 `getSupportedModes()` 里选 | audit P0-3 |
| 每次报错 | `MirrorService` 缺 `MediaProjection.Callback`；`Permissions` 把 `pm grant` 的非空输出当成功；`DisplayConfig` 把 `app:ERR` 拼进结果 | `MirrorService.kt:38-82`、`Permissions.java:29-58`、`DisplayConfig.java` |
| 8 秒后自动改回去 | `pending` key 只含 `displayId`，重复点击不重置；命令失败也计时；成功后不刷新 | `HomeScreen.kt:99/197-210/250/507-509` |
| 转到单应用/扩展屏失败 | `LaunchOnDisplay` 只 `su am start --display`；无 `ActivityOptions.setLaunchDisplayId`/Shizuku 回退 | `LaunchOnDisplay.java`；audit P1-14 |
| 输入设备跑到外接屏/消失 | `InputRouter` 只处理 root；`dumpsys input` 需要 shell；外接屏拔掉后 `AssociatedDisplayUniqueIdByDescriptor` 仍残留 | `InputRouter.java:29-88/113-140`；`dumpsys input` Device 79 |
| DPI 改不了/报错 | DPI 同样走 `IWindowManager.setForcedDisplayDensityForUser`，应用进程无权限；Shizuku shell 成功但日志显示 `app:ERR` | runtime-evidence §1 |
| 悬浮球选错屏 | `resolveExternalId` 不排除虚拟屏，fallback 任意非 0 display | `FloatingBallService.kt:71-81` |
| 音频不跟屏走 | `AudioRoute` 调 `@SystemApi setPreferredDeviceForStrategy`，缺 `MODIFY_AUDIO_ROUTING`；HDMI/DP 音频最终由 HAL/Policy 决定 | audit P1-15 |

---

## 2. 本机系统/硬件基线（开发时按这个环境验）

| 项 | 值 |
|---|---|
| 设备/平台 | Xiaomi Pad 6 Pro `23046RP50C`；`liuqin` / `taro`；SoC `SM8475`（骁龙 8+ Gen 1） |
| CPU/ABI | 8 核 arm64-v8a；`/proc/cpuinfo` 8 个 processor；Features 含 `i8mm`/`bti` |
| 内存 | MemTotal 11,795,796 kB（约 12GB）；SwapTotal 12,582,908 kB |
| Android | **17 / SDK 37**；`ro.build.version.release=17`；`ro.build.version.codename=REL` |
| HyperOS | `ro.mi.os.version.name=OS4.0`；`code=4`；`incremental=OS4.0.5.27.XMYCNXM` |
| Build | `CP2A.260605.016`；fingerprint `Xiaomi/liuqin/liuqin:17/CP2A.260605.016/OS4.0.5.27.XMYCNXM:user/release-keys` |
| 安全补丁 | `2026-10-01` |
| 厂商层伪装 | `ro.vendor.build.version.release=12`、`ro.vendor.build.version.sdk=31`；**不要用 vendor 值判断 API** |
| 图形 | Adreno GPU；`ro.opengles.version=196610`（GLES 3.2）；Vulkan `adreno` |
| 屏幕密度 | `ro.sf.lcd_density=360`；`density=360`，约 308.9×309.0 dpi |
| 录屏上限 | `ro.media.recorder-max-base-layer-fps=60` → MediaProjection 采集通常 60fps 上限 |
| 虚拟屏上限 | SurfaceFlinger build config `MAX_VIRT_DISPLAY_DIM=4096` → 单边最大 4096px |
| DP | `ro.boot.dp=0x20`；`card0-DP-1` 当前 `disconnected`（Mi Monitor 当前未接） |
| Root/Shizuku | Magisk；`/debug_ramdisk/su` 可用；Shizuku 运行中；`su 2000` = shell context `u:r:magisk:s0` |

### 2.1 内置屏模式（display 0）

面板 native：**1800×2880**；当前系统旋转 1（ROTATION_90），逻辑 app 尺寸 2880×1800。

| modeId | 分辨率 | 刷新率 |
|---:|---|---:|
| 1 | 1800×2880 | 120 Hz |
| 2 | 1800×2880 | 144 Hz |
| 3 | 1800×2880 | 90 Hz |
| 4 | 1800×2880 | 60 Hz |
| 5 | 1800×2880 | 50 Hz |
| 6 | 1800×2880 | 48 Hz |
| 7 | 1800×2880 | 30 Hz |

- 当前 active：`Mode ID 4, 1800×2880, 60.00 Hz`。
- `defaultModeId=2`（144Hz）；`mDisplayModeSpecs={baseModeId=2 ... primary=(0.0 Infinity) render=(0.0 144.0)}`；`mUserPreferredModeId=-1`。
- Secure 设置：`user_refresh_rate=144`、`miui_refresh_rate=144`、`plugin_refresh_rate=-1`。
- 支持 HDR 类型 `[1,2,3,4]`（Dolby Vision/HDR10/HLG/HDR10+）；`mMaxLuminance=420.0`。

### 2.2 外接 Mi Monitor（历史连接，display 2）

- 名称 `Mi Monitor`；`uniqueId=local:4639175559211316228`；type EXTERNAL；`FLAG_PRESENTATION` / `FLAG_TRUSTED`；`canHostTasks=true`；DP 4。
- Native：**2560×1440@60**（mode 341）。
- 支持 30 个模式：
  - **3840×2160 @ 30/25/24**（无 4K60）
  - **2560×1440 @ 60**
  - **1920×1080 @ 120/100/60/50/30/25/24**
  - 1680×1050@60、1600×900@60、1280×1024@75/60、1440×900@60、1280×800@60、1152×864@75、1280×720@60、1024×768@75/70/60、800×600@75/72/60/56、720×576@50、720×480@60、640×480@67/60
- `density` 历史值 100 dpi；`dumpsys` 曾显示 `enabled: disabled`（断开状态）。
- **重要**：4K30 是显示器 EDID/DP 链路能力上限；软件无法把 4K30 变 4K60。

### 2.3 虚拟屏已证实可创建

历史 `dumpsys display`（`device/zhenduan-external-monitor.txt`）中：

```text
DisplayInfo{"受管理的虚拟显示器", displayId 14, ... real 2560 x 1440,
  mode 379, renderFrameRate 60.0, type VIRTUAL,
  uniqueId "virtual:com.android.shell,0,受管理的虚拟显示器,2",
  density 330, layerStack 14, owner com.android.shell (uid 0),
  canHostTasks true}
```

说明 HyperOS 4 / Android 17 上，**Shizuku shell 身份可以创建 `projection=null` 的 trusted virtual display，且能承载 App**。参考 `android-display-extend` / `android-display-mirror` 的实现。

### 2.4 输入设备

`dumpsys input` 当前 16 个设备；关键：

```text
Device 79: Xiaomi Smart Pen Keyboard
  IsExternal: true
  Sources: KEYBOARD
  AssociatedDisplayUniqueIdByDescriptor: local:4639175559211316228
```

外接 Mi Monitor 已断开，但键盘仍关联到它的 uniqueId。**HyperOS 会持久保留关联**；`restoreAll` 必须在启动、`onDisplayRemoved`、悬浮球长按时把外设重新关联到 `Display.DEFAULT_DISPLAY` 的 uniqueId。

### 2.5 音频与无线

- 音频：当前无 HDMI/DP sink；历史见 `USB-Audio - REDMI 电脑音箱 2 Pro`；内置 speaker 活动。`MODIFY_AUDIO_ROUTING` 缺失，`AudioRoute` 不可靠。
- Wi-Fi：`WIFI_FEATURE_P2P`、`WIFI_FEATURE_WFD_R2`、`AP_STA`、`AWARE`、`LOW_LATENCY`、`MLO`；`init.svc.wifidisplayhalservice=running`；有 `p2p0`/`virp2p` 接口。
- `dumpsys media_router` 只看到 `com.google.android.gms/.cast.media.CastRemoteDisplayProviderService`（Cast）与 `SystemMediaRoute2Provider`；**没有 Wi-Fi Display/Miracast provider**。系统设置里的“无线显示”入口在 HyperOS 4 上不可依赖。
- 手机网络：`wlan0=10.152.189.39/24`、`virp2p=192.168.49.3/24`、`tun0=10.6.22.4/24`。

### 2.6 编码器（本机实测 `media_codecs_cape*.xml`）

| 编码器 | 最大尺寸 | 声明性能点 | 实测/性能 XML |
|---|---|---|---|
| `c2.qti.avc.encoder` | 4096×2176 | 4K30、3840×2160@60、1080p240、720p480 | 1080p 67–148fps；720p 134–295；4K 17–38 |
| `c2.qti.hevc.encoder` | 4096×2176 | 4K30、3840×2160@60、1080p240、720p480 | 1080p 64–141；720p 133–293；4K 17–38 |
| `c2.qti.hevc.encoder.cq` | 512×512 | 512×512@2025 | CQ 小图模式 |
| `c2.android.av1.encoder` | 软件 | 720p 20–35fps | 无硬件 AV1 |

结论：H.264 默认、HEVC 质量档；AV1 仅软件、不要默认；4K60 编码不要按满帧承诺。MediaProjection 采集上限 60fps，120/144Hz 虚拟屏只对本地渲染有意义，网络投屏仍应 60fps。

### 2.7 4K 虚拟屏与“硬件能发挥多少”的三层上限

用户目标“平板屏幕只有 2K，但虚拟屏要 4K，帧率尽量高”，技术上要拆成三层，不能用一个数字承诺：

| 层 | 决定因素 | 本机实测/性质 | 对 4K 的意义 |
|---|---|---|---|
| **虚拟屏内部渲染** | `ro.surface_flinger.max_virtual_display_dimension`（本机 4096）+ GPU/显存 + SurfaceFlinger | 3840×2160 在 4096 上限内；虚拟屏分辨率独立于物理面板 | **在 GPU 能合成的前提下，2K 面板可创建 4K 虚拟屏（需真机 smoke test）**；App 在虚拟屏内按 4K 布局/渲染 |
| **显示输出** | 外接屏 EDID/DP 模式或宿主 Presentation 的 Surface 尺寸 | Mi Monitor 4K 只有 30Hz，native 2K60；Presentation 会把 4K 内容缩到宿主尺寸 | 4K 虚拟屏不等于 4K 像素到达屏幕；要真 4K 输出需 4K 显示器/4K 采集卡/4K 编码流 |
| **编码/无线传输** | `MediaCodecInfo.VideoCapabilities` 最大宽高 + `PerformancePoint` + 实测帧率/热 | 本机 `c2.qti.avc/hevc` 最大 4096×2176；4K 实测 17–38fps | **本机 4K 现实档是 30fps 左右，不是 4K60/144**；其他设备用运行时探测，不写死 |

**产品策略（设备无关）**：
- UI 分“虚拟屏分辨率/刷新率”和“输出/编码分辨率/帧率”两组，分别显示上限和当前值。
- 默认档：**4K30（质量）/ 2K60（均衡）/ 1080p120（高刷）**；用户选“最高”时，先跑 `areSizeAndRateSupported()` + `PerformancePoint.covers()`，再用 3–5 秒实测帧率确认，失败自动回退。
- 虚拟屏“本地展示”模式可以请求 4K/120Hz（只受 SurfaceFlinger/GPU 限制）；“无线编码”模式必须按编码器能力降档（本机 4K→30fps）。
- 不把 `MAX_VIRT_DISPLAY_DIM=4096`、`SM8475`、`23046RP50C` 写死；运行时读 property/能力表，允许 OEM 设备 profile 覆盖。

更完整的通用矩阵、API 探测字段和 Android 13–17 分支见 `4k-virtual-display.md`（追加调查）；**4K 创建必须先在目标机跑 smoke test，失败则回退 2K。**

---

## 3. 关键实测证据（最值得先看的三条）

### 3.1 假授权 → SecurityException

Lumen“日志”页原文：

```text
ERR clearForcedDisplayDensityForUser SecurityException: Access denied, requires: android.permission.WRITE_SECURE_SETTINGS | shizuku:OK clearForcedDisplayDensityForUser
```

`dumpsys package dev.lumen.screen` 的 requested permissions 无 `WRITE_SECURE_SETTINGS`；同机 `io.github.jqssun.displayextend` 有且 `granted=true`。说明 **`grant:root:OK` 不是授权成功，只是 `pm grant` 命令退出 0；应用进程随后必然被拒，Shizuku 路径成功**。

### 3.2 模式偏好 ≠ active mode

```text
$ cmd display set-user-preferred-display-mode 1800 2880 144.00002 0 true
rc=0
$ cmd display get-user-preferred-display-mode 0
User preferred display mode: 1800 2880 144.00002
$ cmd display get-active-mode 0
Mode ID: 4, Resolution: 1800x2880, Refresh Rate: 60.00 Hz
```

`power-reset 0` 后仍 60Hz；`clear-user-preferred-display-mode` 后回到 `-1 -1 0.0`。所以 **HyperOS 的 DisplayModeDirector/动态刷新策略没有因为 user preferred 改 active mode**；外接屏是否同样需实机复测，但 Lumen 不能把“写入偏好”当“切换成功”。

### 3.3 Lumen UI 的 120Hz 是假“当前值”

同一时刻：

```text
Lumen 显示：当前：1800×2880 @ 120Hz · 360dpi
系统：Mode ID 4, Resolution 1800x2880, Refresh Rate 60.00 Hz
```

`DisplayRepository.java:70-78` 用 `d.getMode()`；HyperOS 上该值不等同于系统 active mode。UI 必须读 `get-active-mode`/`dumpsys display`，或明确写“偏好/最高支持/当前 active”。

---

## 4. Bug 清单（按优先级；完整 37 条见 `lumen-audit.md`）

### P0（必须马上修）

| ID | 位置 | 问题 | 修复 |
|---|---|---|---|
| P0-1 | `AndroidManifest.xml:4-8`、`Permissions.java:19-20` | 未声明 `WRITE_SECURE_SETTINGS`；`pm grant` 假成功，应用进程显示写入必失败 | Manifest 声明 `WRITE_SECURE_SETTINGS`（`tools:ignore="ProtectedPermissions"`）；用 `checkSelfPermission` 真实校验；日常操作优先直接走 Shizuku binder，不要依赖自授权 |
| P0-2 | `DisplayConfig.java:83-90`、`ShizukuBridge.java:177-200` | 模式切换只写 `setUserPreferredDisplayMode`；HyperOS 只存偏好不改 active；3 参分支固定 `storeMode=false`；且写入的 W/H/R 必须精确命中 `getSupportedModes()` | `storeMode=true`；从 `getSupportedModes()` 原样取 W/H/R（float 精确匹配）再写入；读回 `get-user-preferred` 与 `get-active-mode`；active 未变则提示“系统动态刷新策略覆盖”，不要报成功 |
| P0-3 | `DisplayConfig.java:26-34`、`WindowManagerBridge.java:50-56` | 自定义宽高走 `setForcedDisplaySize`，只改逻辑尺寸，不改 HDMI/DP 物理模式 | UI 拆分“逻辑分辨率（会缩放）”与“输出模式（仅显示器支持列表）”；不要承诺任意物理分辨率 |
| P0-4 | `MirrorService.kt:38-82` | 未注册 `MediaProjection.Callback`；targetSdk 37 下每次 `createVirtualDisplay` 抛异常；虚拟屏 metrics 用服务屏而非外接屏 | `getMediaProjection` 后立刻 `registerCallback`（主线程 Handler）；`display.getRealMetrics`/`createDisplayContext` 取外接屏值；`surfaceChanged` 处理重建；异常上报 UI |

### P1（直接影响体验，下一批）

| ID | 位置 | 问题 | 修复 |
|---|---|---|---|
| P1-1 | `Permissions.java:29-58` | 非空输出/不包含 error 就当成功，掩盖真实失败 | 只认 `checkSelfPermission` 或 Shizuku 真实返回；不要缓存假成功 |
| P1-2 | `DisplayRepository.java:70-78` | 用 `Display.Mode` 当当前分辨率/刷新率，UI 永远显示旧值 | 读 `dumpsys display`/`cmd display get-active-mode`，同时显示 preferences |
| P1-3 | `HomeScreen.kt:99,197-210` | pending key 只有 displayId，重复点击不重置；多屏操作互相取消 | 用 `data class Pending(seq, displayId, kind, token)`，按 seq/display 分 Job |
| P1-4 | `HomeScreen.kt:130-136,507-509` | 命令异步/失败也启动 8 秒回滚，覆盖正常设置 | `runCmd` 返回结果；仅成功且读回通过才启动回滚；失败不启动 |
| P1-5 | `HomeScreen.kt:250` | 操作成功/点“保留”不 refresh，界面显示旧参数 | 成功后 `refresh()`；保留也刷新 |
| P1-6 | `HomeScreen.kt:99` | 回滚只存在 Composable `remember`，Activity 重建/进程死亡丢失 | 移到 Service/ViewModel/持久状态；或每次操作重新确认 |
| P1-7 | `MirrorService.kt:68` | `Presentation` 内未限定 `resources` 解析到外层 Service（平板），虚拟屏尺寸/DPI 错 | 用 `display.getRealMetrics` 或 `createDisplayContext(display).resources.displayMetrics` |
| P1-8 | `HomeScreen.kt:188-192`、`MirrorService.kt:73-82` | `createScreenCaptureIntent()` 未固定整屏；Android 14+ 用户可选单应用 | 用 `MediaProjectionConfig.createConfigForDefaultDisplay()`（或 API 37 Builder 只留 `PROJECTION_SOURCE_DISPLAY`） |
| P1-9 | `FloatingBallService.kt:71-81` | 悬浮球可能选到虚拟屏；fallback 任意非 0 | 过滤 `type==TYPE_EXTERNAL` 或 `FLAG_PRESENTATION && type!=TYPE_VIRTUAL` |
| P1-10 | `FloatingBallService.kt` 触摸回调 | 长按恢复后 ACTION_UP 又 toggle | 长按设 `suppressClick`，ACTION_UP 清空 |
| P1-11 | `FloatingBallService.toggle` | 主线程执行 `isOnExternal`/root `dumpsys input`，易 ANR | 放 `Dispatchers.IO`/Thread |
| P1-12 | `InputRouter.java:113-140` | `isOnExternal` 依赖 root `dumpsys input`；Shizuku-only 永远错 | 用 Shizuku `IInputManager`/`dumpsys input` |
| P1-13 | `InputRouter.java:63-88` | `internalUid` 为空仍 remove association，键鼠搁浅 | 先拿到 internal uniqueId，空则拒绝 remove |
| P1-14 | `LaunchOnDisplay.java` | 只 root `am start --display`，无 ActivityOptions/Shizuku 回退 | 优先 `ActivityOptions.setLaunchDisplayId`；失败用 `IActivityTaskManager.startActivity` |
| P1-15 | `AudioRoute.java` | `setPreferredDeviceForStrategy` 缺 `MODIFY_AUDIO_ROUTING`，永远失败 | 不要宣称可切 HDMI 音频；先能力探测，失败明确提示 |
| P1-16 | `WindowManagerBridge/ShizukuBridge` | 只按“无异常”判成功，HyperOS 静默忽略也显示 OK | 所有写操作读回校验（size/density/rotation/mode） |
| P1-17 | `HiddenApiBypass` 注入时机 `onCreate` | Android 17 冷启动早期 hidden API 访问可能已失败 | 移到 `attachBaseContext`，或改用 Shizuku binder 免反射 |

### P2（体验/维护）

包含：POST_NOTIFICATIONS 不请求（P2-1）、悬浮球非前台服务（P2-2）、InputRouter 无 port fallback（P2-4）、RootShell 2000 行阻塞（P2-5）、自定义宽高无校验（P2-6）、`resetSize`/`resetModePref` 不彻底（P2-7）、`DisplayRepository.uniqueId` 永远空（P2-8）、Shizuku 监听不注销（P2-9）、density 硬编码 userId=0（P2-10）、构建快照缺文件（P2-11，已由 PC 服务器补回）、Shizuku 13.x 兼容（P2-12）、内置屏也显示 F2/F3（P2-13）、缺 DisplayListener（P2-14）、`storeMode=false`（P2-15）、`findMethod` 按参数个数匹配（P2-16）。详见 `lumen-audit.md`。

---

## 5. HyperOS 4 / Android 17 适配要点

1. **`setForcedDisplaySize` 只是逻辑覆盖**：改 `DisplayInfo.logicalWidth/Height`，应用按新尺寸布局；SurfaceFlinger 再缩放到当前物理面板。不会改变 HDMI/DP 时序，也不会让显示器 EDID 多出新模式。要改物理输出只能在 `Display.getSupportedModes()` 里选模式。
2. **`setUserPreferredDisplayMode` 只是偏好，而且必须精确命中**：本机实测写入 `144.00002` 成功，但 `get-active-mode` 仍 Mode 4/60Hz。原因是 `LocalDisplayAdapter` 会用 `findMode(width,height,refreshRate)` 在 `mSupportedModes` 中**精确匹配**，匹配不到就是 `INVALID_MODE_ID`，DMD 不会产生用户偏好投票（`cmd display` 自身也用同样的 3 参数 `new Display.Mode(w,h,r)`，所以这不是 Lumen 构造器写法的问题；Lumen 的 3 参反射与 public `Display.Mode.Builder` 等价）。`refreshRateOverride` 只影响按 UID 的渲染帧率，不会切换物理 mode。**UI 必须同时显示“偏好/当前 active/最高支持”。**
3. **MediaProjection 三件套**：
   - `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` 必须在 `getMediaProjection()` 之前（Lumen 已做对）；
   - `getMediaProjection()` 后立刻 `registerCallback`；
   - 一个 token 只能 `createVirtualDisplay()` 一次；旋转/尺寸变化用 `VirtualDisplay.resize()/setSurface()`，不要重复申请/重建。
4. **Android 14+ 屏幕捕获范围**：`createScreenCaptureIntent()` 默认让用户选“整屏/单应用”；整屏产品必须用 `MediaProjectionConfig.createConfigForDefaultDisplay()`。Android 17 可用 `MediaProjectionConfig.Builder` 的 `setSourceEnabled(PROJECTION_SOURCE_DISPLAY/APP, ...)` 控制候选源；但该 Builder 受 `appContentSharing` flag 控制，flag 关闭时构造会抛 `UnsupportedOperationException`，需 try/catch 回退到 `createConfigForDefaultDisplay()`。单应用“应用屏幕共享”不是独立实例，原应用仍在主屏。
5. **projection-backed VirtualDisplay 只能镜像**：Android 17 的 `VirtualDisplayAdapter.shouldOnlyMirror()` 判断 `mProjection != null`，为 true 时 `LogicalDisplay.validateCanHostTasksLocked()` 返回 false，`DisplayInfo.canHostTasks=false`。要“虚拟屏跑 App”，必须 `projection=null` + `TRUSTED/OWN_DISPLAY_GROUP/DEVICE_DISPLAY_GROUP` flags，由 Shizuku **shell uid 2000** 创建；`createVirtualDisplay` 的 `packageName` 必须与调用 uid 匹配（传 `"com.android.shell"`）。root uid 0 在 AOSP 有 `ROOT_UID` 特例，但 `ownerUid=0`/SELinux/厂商策略常使 trusted display 不可靠，参考实现会主动 `setuid(SHELL_UID)`。
6. **`VirtualDisplayConfig.Builder`**：`new Builder(name, width, height, dpi).setSurface(surface).setFlags(flags)`；`setRequestedRefreshRate(float)` 在 API 34+ 可用于自定义刷新率，但 **android-display-mirror 源码明确注释“不设 refresh rate，某些面板合成相位对不上会黑屏”**，应默认不设、做成实验开关。
7. **`ACCESS_LOCAL_NETWORK`**：Android 17 新增的运行时权限（`NEARBY_DEVICES` 组）。targetSdk 37+ 的 App 访问局域网（Wi-Fi 直连、WebRTC 本地候选、mDNS）必须 Manifest 声明 + 运行时申请，否则 TCP 超时/UDP EPERM；targetSdk ≤36 由 `INTERNET` 隐式覆盖，不要在旧 target 上加。网络投屏还需 `INTERNET`；音频采集需 `RECORD_AUDIO`。
8. **前台服务/通知**：`FOREGROUND_SERVICE_MEDIA_PROJECTION` 已声明；`POST_NOTIFICATIONS` 声明但从未请求，Android 13+ 通知不可见，用户看不到正常状态，只看到错误 Toast。
9. **Hidden API / Shizuku / root**：Lumen 用 `HiddenApiBypass 6.1` + 反射；Android 17 上建议把 `IDisplayManager`/`IWindowManager`/`IInputManager` 全部改成 `ShizukuBinderWrapper` 直调，减少对 `HiddenApiBypass` 的依赖；`Shizuku 13.1.5` 的 `newProcess` 反射也要兜底。另：`RootShell.exec` 用 `new ProcessBuilder("su","-c",...)`，本机 PATH 没有 `su`（只有 `/debug_ramdisk/su`），所以 App 的 root 路径总是失败——要么只用 Shizuku，要么检测 Magisk 的绝对路径。
10. **构建环境**：`compileSdk/targetSdk 37`、JDK 17、AGP 9.4.1、Kotlin 2.2.10；`local.properties` 当前是 Windows SDK 路径，Linux/CI 要改 `sdk.dir` 或用 `ANDROID_HOME`。`app-release.apk` 是旧的 0.13.0-m1，调试请用 `app-debug.apk`（0.19.0-m1，29,981,747 bytes）。

---

## 6. 目标功能设计（虚拟屏 + 自定义 + 单应用/整屏 + 有线/无线）

### 6.1 能力模型

```text
CaptureSource（采集源）
  ├─ PhysicalDisplaySource：外接 HDMI/DP 物理屏（F1 镜像）
  ├─ ProjectionSource：MediaProjection 整屏/单应用（M1/M5）
  └─ VirtualDisplaySource：Shizuku trusted 虚拟屏（M4）
        │
        ├─ 本地宿主：Presentation/Activity 显示到外接屏
        └─ 编码宿主：MediaCodec input Surface → 网络
```

### 6.2 创建虚拟屏（M4 核心）

参考 `android-display-extend/job/CreateVirtualDisplay.java` / `android-display-mirror/job/CreateVirtualDisplay.java`：

```java
int flags = VIRTUAL_DISPLAY_FLAG_PUBLIC
        | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        | VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
        | VIRTUAL_DISPLAY_FLAG_TRUSTED
        | VIRTUAL_DISPLAY_FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS
        | VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
        | VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
        | VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED
        | VIRTUAL_DISPLAY_FLAG_DEVICE_DISPLAY_GROUP; // Android 14+
VirtualDisplayConfig config = new VirtualDisplayConfig.Builder("lumen-vd", w, h, dpi)
        .setSurface(surface)
        .setFlags(flags)
        // .setRequestedRefreshRate(refresh) // 默认不设，避免某些面板黑屏
        .build();
int displayId = IDisplayManager.Stub.asInterface(
        new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display")))
        .createVirtualDisplay(config, callback, /*projection=*/ null, "com.android.shell");
```

- **`projection=null` + `TRUSTED/OWN_DISPLAY_GROUP`** → `canHostTasks=true`，可以承载 App。
- 虚拟屏的 `Surface` 可以是：外接屏上 `Presentation`/Activity 的 `SurfaceView`（本地扩展），或 `MediaCodec.createInputSurface()`（无线编码）。
- **单应用**：`ActivityOptions.makeBasic().setLaunchDisplayId(displayId)` 启动目标包；若被 HyperOS 拦截，回退 Shizuku `IActivityTaskManager.startActivity` 或 root `am start --display`；启动后校验 `DisplayInfo.canHostTasks` 与 `displayId`。
- **整屏镜像**：`MediaProjectionConfig.createConfigForDefaultDisplay()` + `MediaProjection.createVirtualDisplay(..., AUTO_MIRROR, encoderSurface/surface, ...)`；不能承载 App。
- **触摸**：参考 Extend `ManagedVirtualDisplayActivity` 的坐标变换（按 `display.getRotation()` 处理 0/90/180/270）后 `IInputManager.injectInputEvent(event, 0)`；或用 `InputRouter` 关联外设。

### 6.3 有线/无线路径对比

| 路径 | 延迟 | 画质/参数 | 接收端 | 建议 |
|---|---|---|---|---|
| USB-C DP Alt Mode（现有 F1） | 最低（直通，无编码） | 取决于显示器 EDID；本机 2560×1440@60、4K30 | 显示器 | **M1 保留**；先修 P0 |
| USB ADB + scrcpy 协议 | 低（50–100ms LAN） | 分辨率/码率/帧率完全可控 | PC 装 scrcpy/Lumen 接收器 | **M2 主线** |
| 纯 TCP 直连（自研 scrcpy 兼容） | 低 | 完全可控 | PC/Lumen 接收器 | **M3 主线**；端口默认 27183，mDNS `_lumen._tcp` |
| WebRTC | 中（100–250ms，可调 60–120ms） | 自适应码率/弱网好 | 浏览器零安装 | M3 可选 |
| Miracast（系统） | 中–高（100ms–1s） | 系统协商，参数少 | 电视/Windows 无线显示 | 兜底；HyperOS 未暴露 provider |
| AirPlay/Moonlight（集成 Mirror） | 低–中（50–150ms） | Mirror 提供设置 | Mac/Apple TV/Moonlight 客户端 | **短期补位**，深链 `OPEN_OVERVIEW` |

推荐顺序：**M1 修 P0 → M2 USB scrcpy 兼容 → M3 TCP 直连（WebRTC 可选）→ M4 单应用虚拟屏**；时间紧可先集成 Mirror 顶无线需求，但需接受两个 App 的体验分裂。

### 6.4 直接集成 Mirror 的入口

```kotlin
val intent = Intent("io.github.jqssun.displaymirror.action.OPEN_OVERVIEW").apply {
    setPackage("io.github.jqssun.displaymirror")
    addCategory(Intent.CATEGORY_DEFAULT)
}
if (intent.resolveActivity(packageManager) != null) startActivity(intent)
```

- Mirror 已实现 AirPlay 2/1、Moonlight/Sunshine、DisplayLink；开源 GPL-3.0。
- 缺点：跨应用、无法读会话状态、依赖第三方版本；只适合短期补位。

---

## 7. 参考实现（PC 端可直接 clone）

| 项目 | 本地路径 / 链接 | 可复用模块 |
|---|---|---|
| jqssun/android-display-extend | 本地 `/root/workspace/android-display-extend-main`；<https://github.com/jqssun/android-display-extend>（GPL-3.0） | `job/CreateVirtualDisplay.java`（`VirtualDisplayConfig` + `IDisplayManager.createVirtualDisplay`）、`job/DisplayFlags.java`、`ManagedVirtualDisplayActivity.java`（虚拟屏宿主 + 触摸注入）、`MirrorIntegrationHelper.java` |
| jqssun/android-display-mirror | 本地 `/root/workspace/android-display-mirror-main`（HEAD `934198667d2359ca69c1ead118157d7d8a539c7d`）；<https://github.com/jqssun/android-display-mirror>（GPL-3.0） | `ProjectionService.java`（MediaProjection 生命周期/registerCallback）、`job/CreateVirtualDisplay.java`（projection=null trusted 虚拟屏）、`sunshine/SunshineServer.java`/`ProjectViaSunshine.java`（Sunshine/Moonlight）、`airplay/AirPlayService.java`/`AirPlayEncoder.java` |
| Genymobile/scrcpy | <https://github.com/Genymobile/scrcpy>（GPL-3.0-or-later） | `SurfaceEncoder.java`、`ScreenCapture.java`、`NewDisplayCapture.java`、`DesktopConnection.java`、协议文档 `doc/develop.md` |
| LizardByte/Sunshine | <https://github.com/LizardByte/Sunshine>（GPL-3.0） | 低延迟串流主机架构（若自研 Moonlight 发送端） |
| WebRTC / webrtc-sdk | <https://webrtc.org/>、<https://github.com/webrtc-sdk/webrtc>（BSD-3） | `ScreenCapturerAndroid`、`HardwareVideoEncoderFactory` |
| Shizuku | <https://github.com/RikkaApps/Shizuku>、<https://github.com/RikkaApps/Shizuku-API> | shell 权限 binder 调用 |

> 所有参考项目为 GPL-3.0（scrcpy/Sunshine/Mirror/Extend），Lumen 也是 GPL-3.0-or-later；复用代码需保留版权/许可，修改文件需提供源码。

---

## 8. 修复与验收顺序

| 阶段 | 内容 | 验收 |
|---|---|---|
| 第 1 周 | P0-1/P0-4/P1-1：Manifest、真实授权检查、MediaProjection Callback、错误日志降噪 | 连续 10 次镜像无 `IllegalStateException`；日志不再显示 `app:ERR` 作为用户可见错误 |
| 第 2 周 | P0-2/P0-3/P1-2/P1-5：模式/尺寸语义、读回校验、UI refresh | 对外接屏选 2560×1440@60、1920×1080@120，`get-active-mode` 与 UI 一致；内置屏明确显示“动态刷新，active=60” |
| 第 3 周 | P1-3～P1-14：回滚 token、悬浮球、输入路由 | 连点/切屏/拔插后不残留、不二次 toggle、键鼠回主屏 |
| 第 4–6 周 | M4：虚拟屏 + 单应用/整屏 + 触摸 | `dumpsys display` 出现 VIRTUAL display，`canHostTasks=true`；App 可启动；旋转 0/90/180/270 触摸正确 |
| 第 7–10 周 | M2/M3：scrcpy 协议 + USB/TCP；可选 WebRTC | PC 端 1080p60/1440p60 稳定；延迟目标 <100ms（局域网）；断线重连 |

详细验收矩阵见 `research/lumen-fix-plan.md` §5。

---

## 9. 交付物与原始证据

| 文件 | 用途 |
|---|---|
| `research/lumen-audit.md` | 37 条完整 bug 审计（P0×4/P1×17/P2×16），每条含文件:行号/根因/证据/修复 |
| `research/runtime-evidence.md` | 本机真机实测证据（假授权、模式偏好、UI 错值、输入残留、命令通道） |
| `research/device-inventory.md` | 本机系统/显示/编码/音频/WiFi 基线 |
| `research/android-platform.md` | Android 17/HyperOS 4 API 与 AOSP 依据（202 行，已交付：setForcedDisplaySize 语义、Display.Mode/setUserPreferredDisplayMode 精确匹配、MediaProjection/VirtualDisplayConfig、ACCESS_LOCAL_NETWORK、EDID 限制） |
| `research/wireless-casting.md` | 有线/无线投屏架构、scrcpy/WebRTC/Miracast 对比、M1–M4 路线 |
| `research/4k-virtual-display.md` | 4K 虚拟屏三层上限、Android 13–17 兼容路径、能力探测 JSON、设备无关档位矩阵 |
| `research/device-matrix.csv` | 分发前的设备类别/Android 版本/4K 策略验收矩阵 |
| `research/capability-profile-xiaomi-pad6pro.json` | 本机能力探测样例 JSON（字段结构可复用，数值只作样例） |
| `research/capability-probe.sh` | PC `adb` 侧能力采集脚本 |
| `research/lumen-fix-plan.md` | 按 P0/P1/M4/M5 的可执行修复清单与代码片段 |
| `research/device/` | 原始 `dumpsys`/`getprop`/codec XML/display 快照（约 2.8MB） |

### 复现命令提示

```bash
# 系统显示命令必须用 shell context（不是 root/magisk context）
/debug_ramdisk/su 2000 -c 'cmd display get-active-mode 0'
/debug_ramdisk/su 2000 -c 'cmd display get-supported-modes 0'
# 查看 Lumen 包权限
adb shell dumpsys package dev.lumen.screen
# 查看外接屏/虚拟屏
adb shell dumpsys display
# 查看输入关联
adb shell dumpsys input | grep -A8 'Device .*:'
```

> `mcp__phone__android_shell` 的 root 通道（uid=0 / `u:r:magisk:s0`）执行 `cmd display`/`wm` 会报 `Failed transaction (2147483646)`；用 `/debug_ramdisk/su 2000 -c`。另：`su 2000` 的 stdout 重定向到 `/sdcard` 也可能触发同一限制，必要时直接读回再落盘。

---

## 10. 一句话给 PC 端开发

**先把现有 F1 的 4 个 P0 修完（尤其 Manifest 权限和 MediaProjection callback），再把“虚拟屏”作为独立模块按 Extend/Mirror 的 `projection=null + VirtualDisplayConfig + IDisplayManager` 方案实现；无线不要自研 Miracast，优先 scrcpy 兼容/集成 Mirror。** 这样用户感知的“分辨率改不了/每次报错/不适配澎湃 4”会先消失，然后才谈新功能。
