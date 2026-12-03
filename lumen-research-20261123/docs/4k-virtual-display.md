# 虚拟屏 4K + 帧率最大化 + 不绑定本机平板

> 范围：Lumen 在“不镜像本机平板”的前提下，创建 4K（3840×2160）虚拟屏、尽量提高帧率、并给出设备无关的验收方法。
> 证据：AOSP/SDK 源码为**已确认**；Android 17 框架内部经 crDroid 17.0 镜像核对；HyperOS/具体编码器为**本机实测或性能 XML**，均已标注。

## 0. 结论速览

- **2K 面板设备可以创建 4K 虚拟屏**：虚拟屏是独立于物理面板的逻辑显示设备；限制来自 HWC/SurfaceFlinger 的 `max_virtual_display_dimension` 和编码器能力，不是面板分辨率。
- 本机 `ro.surface_flinger.max_virtual_display_dimension=4096`，3840×2160 的宽、高都 ≤4096，因此**允许创建**；如果 OEM 把它设为 0（AOSP 默认为 0 = 不限制）或更小值，则行为不同，必须运行时查询。
- “虚拟屏内部渲染分辨率 / SurfaceFlinger 输出 / 编码分辨率”是三个独立配置点；4K 虚拟屏不等于 4K HDMI 输出，也不等于 4K 编码。
- 4K 帧率不能承诺 60/144：本机 `c2.qti.avc.encoder`/`c2.qti.hevc.encoder` 的 4K 性能 XML 为 17–38fps，且 MediaProjection 采集上限 60fps；4K30 可作为推荐档，4K60 只能“探测通过才选”。
- Shizuku（shell uid 2000）是通用首选；root 虽在 AOSP `validatePackageName()` 有 ROOT_UID 特例（不会因 package 名不匹配直接失败），但 ownerUid=0、SELinux/厂商策略会使 trusted display 不可靠，参考实现主动降到 shell uid。

## 1. 2K 面板能否创建 4K 虚拟屏

### 1.1 三个分辨率互相独立

| 层 | 由谁决定 | 4K 的含义 |
|---|---|---|
| 虚拟屏内部渲染分辨率 | `VirtualDisplayConfig.Builder(name, width, height, dpi)` 或 `VirtualDisplay.resize(w,h,dpi)` | SurfaceFlinger 按 3840×2160 为该虚拟 display 合成图层 |
| SurfaceFlinger 输出 | 虚拟屏绑定的 `Surface`（`SurfaceView`/`ImageReader`/`MediaCodec` 输入 surface）及 HWC 虚拟 display 分配 | 输出 buffer 可以是 4K、2K 或 1080p；HWC 可做缩放/格式转换 |
| 编码分辨率 | `MediaFormat.KEY_WIDTH/KEY_HEIGHT`、`MediaCodec` 输入 surface 尺寸 | 编码器按自己的能力与性能点处理，不等于虚拟屏尺寸 |
| 物理面板/HDMI | 内置 panel 的 `Display.Mode` 或外接屏 EDID mode | 内置 2K 面板只影响“在本机窗口里预览”的缩放，不影响离屏虚拟屏/编码尺寸 |

因此：**2K 平板创建 4K 虚拟屏在概念上完全成立**；如果只是把 4K 虚拟屏内容显示在本机 2K 面板的 `Presentation` 窗口里，最终看到的是缩放后的 2K，但虚拟屏内部与编码仍可按 4K 处理。

### 1.2 `ro.surface_flinger.max_virtual_display_dimension` 的限制

AOSP `HWComposer` 读取该只读 sysprop，并在 `allocateVirtualDisplay()` 中检查**单边最大值**：

```cpp
// frameworks/native/services/surfaceflinger/DisplayHardware/HWComposer.cpp
mMaxVirtualDisplayDimension(static_cast<size_t>(
        sysprop::max_virtual_display_dimension(0))),

if (mMaxVirtualDisplayDimension > 0 &&
    (width > mMaxVirtualDisplayDimension || height > mMaxVirtualDisplayDimension)) {
    ALOGE("%s: Resolution %ux%u exceeds maximum dimension %zu", ...);
    return false;
}
```

- sysprop 定义：`prop_name: "ro.surface_flinger.max_virtual_display_dimension"`，`type: Long`，`access: Readonly`；AOSP 代码取不到值时传 `0`，而 `0` 在检查中表示**不限制**（见上 `> 0` 条件）。
- 本机：`getprop ro.surface_flinger.max_virtual_display_dimension` = **4096**；`dumpsys SurfaceFlinger --help` 的 Build configuration 也显示 `MAX_VIRT_DISPLAY_DIM=4096`。
- 4096 允许 3840×2160（宽高均小于 4096）；**4096×4096 是上限，5120×2880 这类单边超限会在 HWC 分配阶段失败**。
- OEM 差异：AOSP 代码取不到属性时传 0（不限制），但 OEM 可在 `system.prop`/`vendor.prop` 覆盖为 4096 或其他值（更大或更小）；不能假设所有设备都是 4096。应用应运行时读取并显示“本机最大虚拟屏单边 = N px”，UI 对超过 N 的目标直接禁用。
- 源码：<https://github.com/crdroidandroid/android_frameworks_native/blob/17.0/services/surfaceflinger/DisplayHardware/HWComposer.cpp#L86>、<https://github.com/crdroidandroid/android_frameworks_native/blob/17.0/services/surfaceflinger/sysprop/SurfaceFlingerProperties.sysprop#L160>

> 注意：`max_virtual_display_dimension` 只限制**单边**，不限制总像素；4K 虚拟屏能否真正出图，还取决于 HWC 的虚拟 display 数量、gralloc 内存、GPU 合成能力和编码器输入尺寸。

## 2. Android 13–17 的 flags 与 VirtualDisplayConfig

| Android / API | `TRUSTED` (1<<10) | `OWN_DISPLAY_GROUP` (1<<11) | `DEVICE_DISPLAY_GROUP` (1<<15) | `VirtualDisplayConfig` |
|---|---|---|---|---|
| 13 / 33 | 有，`@SystemApi`（非 public） | 有，`@hide` | **无** | 类 `@hide`，Builder 隐藏；public `DisplayManager` 只有旧版 `createVirtualDisplay(name,w,h,dpi,surface,flags,...)` |
| 14 / 34 | 有，`@SystemApi` | 有，`@hide` | **有，`@hide`** | **public 类 + public Builder**；`DisplayManager.createVirtualDisplay(VirtualDisplayConfig)` 为 public API |
| 15 / 35 | 有 | 有 | 有 | 同 14，Builder 增加 `setHomeSupported` |
| 16 / 36 | 有 | 有 | 有 | Builder 增加 `setDisplayCutout`、`setIgnoreActivitySizeRestrictions`、`setDefaultBrightness`/`setDimBrightness`/`setBrightnessListener` |
| 17 / 37 | 有 | 有 | 有 | 同 16；新增 `VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH=1<<17`（`@FlaggedApi(FLAG_VIRTUAL_SECONDARY_DISPLAYS)`，需 PUBLIC+TRUSTED，且不能与 AUTO_MIRROR/OWN_CONTENT_ONLY/SHOULD_SHOW_SYSTEM_DECORATIONS 同用） |

补充：

- Android 13 的 `VirtualDisplayConfig` 虽然存在，但 `@hide`，普通 App 不能直接引用；Android 14 才成为 public API。
- `TRUSTED`/`OWN_DISPLAY_GROUP` 在 Android 13 已存在，但 `DEVICE_DISPLAY_GROUP` 从 Android 14 才有；minSdk 29 不要在低版本硬编码这些常量。
- Android 17 `setUserPreferredDisplayMode` 从 2 参数变为 `(displayId, mode, storeMode)`；Android 14–16 为 2 参数，兼容代码需按 AIDL 方法参数数量分支。

### 2.1 minSdk 29 兼容写法（API 34 前后分支）

```kotlin
// 公共 API 分支（应用进程；无 Shizuku 时）
if (Build.VERSION.SDK_INT >= 34) {
    val config = VirtualDisplayConfig.Builder("lumen-vd", w, h, dpi)
        .setFlags(flags)                 // 见下方 flag 组合
        .setSurface(surface)
        .build()
    val vd = displayManager.createVirtualDisplay(config) // API 34 public
} else {
    // API 29–33：只用旧版 public API；TRUSTED/OWN_DISPLAY_GROUP 在 13 才有且非 public
    val vd = displayManager.createVirtualDisplay(
        "lumen-vd", w, h, dpi, surface, flags, null, null
    )
}
```

- Shizuku 隐藏 API 分支：`IDisplayManager.createVirtualDisplay(VirtualDisplayConfig, IVirtualDisplayCallback, IMediaProjection, String)` 在 Android 13–17 的 AIDL 都是这个形状（Android 13 的 `VirtualDisplayConfig` 是隐藏类，需 hidden-api stub）；API 34+ 可直接用 public `VirtualDisplayConfig`，API <34 建议只走 `DisplayManager` 旧版 public API，避免反射构造隐藏类。
- `flags` 在 API 34+ 推荐：`PUBLIC|OWN_CONTENT_ONLY|SUPPORTS_TOUCH|TRUSTED|SHOULD_SHOW_SYSTEM_DECORATIONS|OWN_DISPLAY_GROUP|ALWAYS_UNLOCKED|TOUCH_FEEDBACK_DISABLED|DEVICE_DISPLAY_GROUP`；API 33 去掉 `DEVICE_DISPLAY_GROUP`；API 29–32 只用 `PUBLIC|OWN_CONTENT_ONLY|SUPPORTS_TOUCH` 等基础 flag，不要用 TRUSTED/OWN_DISPLAY_GROUP。

## 3. 4K 帧率上限怎么判断

### 3.1 运行时 API

`MediaCodecInfo.VideoCapabilities` 提供：

```java
boolean areSizeAndRateSupported(int width, int height, double frameRate); // API 21+
Range<Double> getSupportedFrameRatesFor(int width, int height);          // API 21+
List<PerformancePoint> getSupportedPerformancePoints();                 // API 31+
boolean PerformancePoint.covers(MediaFormat format);                    // 判断格式是否被性能点覆盖
```

判断顺序：

1. `areSizeAndRateSupported(3840, 2160, fps)`：硬性能力过滤，不通过直接降档。
2. `getSupportedFrameRatesFor(3840,2160)`：看该尺寸下帧率范围。
3. `getSupportedPerformancePoints()`：厂商性能保证；`null` 表示没有声明，不能当失败，但也不能当保证。
4. `MediaCodec.createByCodecName()` + 1–2 秒编码冒烟测试：以实际 PTS/帧数测吞吐；这是最终判据。

### 3.2 本机数据（Xiaomi Pad 6 Pro / HyperOS 4）

- `c2.qti.avc.encoder`（H.264）、`c2.qti.hevc.encoder`（H.265）：最大尺寸 **4096×2176**；性能 XML 声明 4096×2304@30、3840×2160@60、1920×1080@240、1280×720@480。
- 但 4K 性能 XML 实测档仅 **17–38fps**；1080p 67–148fps、720p 134–295fps。HEVC 虽然声明 4K60，但实际 4K 只有 17–38fps。
- `ro.media.recorder-max-base-layer-fps=60`：MediaProjection/录屏链路通常上限 60fps；4K120/144 不要承诺。
- 结论：本机 **4K30 可作为“实验档”**，4K60 只能“`areSizeAndRateSupported` 和性能点通过 + 实测达标”才显示；4K144 不现实。通用 UI 默认推荐 4K30、2K60、1080p120，分别对应“清晰度 / 平衡 / 流畅”。

## 4. 运行时 Capability Probe 与 UI 策略

### 4.1 JSON 字段设计（建议稳定 schema）

```json
{
  "schemaVersion": 1,
  "generatedAt": "2026-11-23T16:00:00+08:00",
  "device": {"manufacturer": "Xiaomi", "model": "23046RP50C", "sdkInt": 37,
             "buildFingerprint": "..."},
  "display": {"internalWidth": 1800, "internalHeight": 2880,
              "internalActiveMode": {"w":1800,"h":2880,"fps":60.0},
              "maxVirtualDisplayDimension": 4096,
              "externalDisplays": [{"id":2,"name":"Mi Monitor","type":"EXTERNAL",
                "modes":[{"w":3840,"h":2160,"fps":30.0},{"w":2560,"h":1440,"fps":60.0}],
                "canHostTasks": true}]},
  "encoders": [{"name":"c2.qti.hevc.encoder","mime":"video/hevc",
    "hardware":true,"maxWidth":4096,"maxHeight":2176,
    "performancePoints":[{"w":3840,"h":2160,"fps":60,"declared":true}],
    "profiles":[{"w":3840,"h":2160,"fps":30,"sizeRateSupported":true,
      "coveredByPerformancePoint":true,"measuredFps":null},
      {"w":3840,"h":2160,"fps":60,"sizeRateSupported":true,
       "coveredByPerformancePoint":true,"measuredFps":38.0}]}],
  "recommendations": [
    {"id":"4k30","w":3840,"h":2160,"fps":30,"codec":"video/hevc",
     "state":"experimental","reason":"HWC 单边≤4096；编码器 4K XML 17–38fps"},
    {"id":"2k60","w":2560,"h":1440,"fps":60,"codec":"video/hevc",
     "state":"recommended","reason":"编码器 2K60 稳定"},
    {"id":"1080p120","w":1920,"h":1080,"fps":120,"codec":"video/hevc",
     "state":"recommended","reason":"1080p 高刷档"}
  ]
}
```

- 每个候选档必须同时有 `sizeRateSupported`、`coveredByPerformancePoint`、`measuredFps` 三个状态；`null` 表示未测，不要显示为“支持”。
- Probe 结果按 `Build.FINGERPRINT` 缓存；系统 OTA、换显示器、换编码器后重新探测。

### 4.2 UI 策略

1. 默认显示三档：**4K30（实验）/ 2K60（推荐）/ 1080p120（流畅）**；4K60、4K120、4K144 只在探测全部通过时出现。
2. 用户点“最高”时，先运行 `areSizeAndRateSupported` + 性能点判断；不通过则弹“设备不支持，已回退到 2K60”，不要静默失败。
3. 4K60 档必须做 1–2 秒编码冒烟测试；实测 <45fps 时标黄提示“可能掉帧/发热”，并建议 4K30。
4. 明确文案：“虚拟屏 4K”不等于“HDMI 输出 4K”，也不等于“编码 4K60”；三者分别显示。
5. 任何 `SecurityException`/`IllegalArgumentException`/黑屏都要捕获并回退到下一档，不允许崩溃。

## 5. Shizuku 与 root 的通用要求

### 5.1 Shizuku（首选）

- Shizuku 服务以 **shell uid 2000** 运行；通过 `ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display"))` 拿到 `IDisplayManager`。
- 需要的 shell 权限（AOSP `packages/Shell/AndroidManifest.xml`，Android 16/17）：
  - `ADD_TRUSTED_DISPLAY`（`TRUSTED`、`OWN_DISPLAY_GROUP`、`setUniqueId` 必需）
  - `ADD_ALWAYS_UNLOCKED_DISPLAY`（`ALWAYS_UNLOCKED`）
  - `ADD_MIRROR_DISPLAY`（`AUTO_MIRROR`；feature-flag 设备上可能不存在）
  - `MODIFY_USER_PREFERRED_DISPLAY_MODE`（`setUserPreferredDisplayMode`）
  - `WRITE_SECURE_SETTINGS`（`setForcedDisplaySize`/density 等）
  - `SET_ORIENTATION`（`freezeDisplayRotation`）
- `createVirtualDisplay` 的 `packageName` 必须是 `"com.android.shell"`，且调用 uid 必须匹配；Shizuku 正好是 shell uid。
- OEM 可能裁剪 shell 权限或改 `DisplayManagerService`；启动时检查 `dumpsys package com.android.shell` 并准备“无 TRUSTED 的回退 flags”（`PUBLIC|OWN_CONTENT_ONLY|SUPPORTS_TOUCH`，只能得到普通可承载显示，无系统装饰）。

### 5.2 root

- AOSP 17 `DisplayManagerService.validatePackageName()` 对 **ROOT_UID 有特例**：`if (uid == ROOT_UID) return true;`，所以 root 直接调用**不一定**因 `"com.android.shell"` 与 uid 0 不匹配而失败；但 `ownerUid` 会变成 0，虚拟屏的 owner/权限语义与正常 shell 创建不同。
- 参考实现 `android-display-mirror-main/shizuku/UserService.java` 在 root 进程里 `Os.setuid(SHELL_UID)` 后才调用显示服务，注释是 “Dropped root to shell UID for trusted display compatibility”；这说明其目标设备上 root-owned trusted display 不可靠（具体是 HyperOS 权限/owner 还是 SELinux，需 logcat 验证，**【未证实】**）。
- root 常见失败原因：`magisk` SELinux domain 访问 display binder 被拒；厂商 DisplayManagerService 对 uid 0/ownerUid 0 的额外校验；`su` 进程上下文与 `cmd display`/`dumpsys SurfaceFlinger` 需要的 shell context 不一致（本机需 `su 2000`）；`ADD_TRUSTED_DISPLAY` 等权限在 OEM shell 包被裁剪。**不要假设 root 一定能建 trusted 虚拟屏**。
- root 仍适合：`am start --display <id>`（启动 Activity）、改 sysfs/DRM、给 App 授予 `WRITE_SECURE_SETTINGS`；不适合直接替代 Shizuku 的 binder 调用。
- `validatePackageName` 源码：<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/DisplayManagerService.java#L1965>
- 若 OEM 既裁 shell 权限又禁止 `su 2000`，应降级：只提供 2K60/1080p120 的 MediaProjection 镜像或普通 `PUBLIC|OWN_CONTENT_ONLY` 虚拟屏。

## 6. 设备无关验收矩阵

| 设备类 | 面板/输出 | 目标虚拟屏 | 预期结论 | 验收判据（全部通过） |
|---|---|---|---|---|
| **2K 平板**（Xiaomi Pad 6 Pro 类，1800×2880@144） | 内置 2K；可选 2560×1440 外接 | 3840×2160@30 实验；2560×1440@60 默认 | 4K 虚拟屏条件可建（`MAX=4096`，需 smoke test）；4K 编码 17–38fps，2K60 稳 | `dumpsys display` 显示 VD 3840×2160、`canHostTasks=true`；`areSizeAndRateSupported(3840,2160,30)` 通过；编码冒烟 ≥27fps；切 4K60 有警告/回退 |
| **1080p 手机**（1080×2400@120 类） | 内置 1080p | 1920×1080@60/120；4K 仅实验 | 1080p120 通常可；4K 受编码器/散热限制 | VD 1920×1080 可建且 `canHostTasks=true`；1080p120 编码 ≥100fps 或明确降 60；4K 档必须有实测数据 |
| **4K 外接屏/电视**（HDMI/DP，EDID 4K@30/60） | 物理 4K；EDID 决定 30/60 | VD 3840×2160；物理输出走 `Display.Mode` | 4K@30 普遍可行；4K@60 只在 EDID 有 4K60 且编码器实测达标时承诺 | `cmd display get-supported-modes` 有 3840×2160@目标；`set-user-preferred-display-mode` 后 `get-active-mode` 匹配；VD+编码 30 秒无掉帧/黑屏 |
| **任意设备通用** | — | 4K/2K/1080p 候选 | 无设备假设，全部由 Probe 决定 | `createVirtualDisplay` 返回 displayId≥0；`VirtualDisplay.getDisplay().isValid()`；`canHostTasks=true`（projection=null）；`am start --display` 能启动测试 Activity；连续 30 秒编码无 crash/黑屏/超过 20% 掉帧 |

验收命令：

```bash
adb shell getprop ro.surface_flinger.max_virtual_display_dimension
adb shell dumpsys SurfaceFlinger --help | grep -i MAX_VIRT_DISPLAY_DIM
adb shell dumpsys display | grep -E "displayId|canHostTasks|type |supportedModes|userPreferredModeId"
adb shell cmd display get-supported-modes <id>
adb shell cmd display get-active-mode <id>
adb shell dumpsys media.codec | grep -iE "c2\.qti|video/avc|video/hevc|3840|2160"
```

> “设备无关”指验收流程不依赖具体机型，但每类设备的通过阈值必须由本机 Probe/编码冒烟结果决定；不允许把某一台 Pad 6 Pro 的 4K30 结果当作所有设备的承诺。

### 6.1 本机 4K smoke test（建议先做）

1. 安装并授权 Android-display-extend / Mirror 参考 APK（两者都支持 managed virtual display；本机已有 Extend 0.0.28）。
2. 在 App 里创建 **3840×2160、30fps、dpi 320** 的虚拟屏（若 UI 没有 4K，用其“自定义分辨率”/Mirror 的 virtual display 入口）。
3. 创建后立刻读回：
   ```bash
   adb shell dumpsys display | grep -E 'DisplayInfo\{|real 3840|canHostTasks|type VIRTUAL|owner'
   adb shell dumpsys SurfaceFlinger --help | grep MAX_VIRT_DISPLAY_DIM
   ```
4. 用 `scrcpy`/Lumen 接收端或 Mirror 的编码预览看实际帧率；不要只看 `areSizeAndRateSupported` 返回值。
5. 记录结果到 `capability-profile.json` 的 `virtualDisplay.max4KTested` / `maxTestedFps`；失败就把 4K 从默认档移除，仅保留 `2K60`。

> 目前本资料包**没有把 4K 创建标为已实测**：本机历史已验证 2560×1440@60 的 trusted 虚拟屏（`device/zhenduan-external-monitor.txt`），4K 仍需上述 smoke test。不要向用户承诺 4K60/144。


## 7. 参考

- AOSP `HWComposer` 与 `max_virtual_display_dimension`：<https://github.com/crdroidandroid/android_frameworks_native/blob/17.0/services/surfaceflinger/DisplayHardware/HWComposer.cpp#L86>、<https://github.com/crdroidandroid/android_frameworks_native/blob/17.0/services/surfaceflinger/sysprop/SurfaceFlingerProperties.sysprop#L160>
- Android 13/14 `DisplayManager`/`VirtualDisplayConfig`：<https://github.com/aosp-mirror/platform_frameworks_base/blob/android-13.0.0_r1/core/java/android/hardware/display/DisplayManager.java>、<https://github.com/aosp-mirror/platform_frameworks_base/blob/android-14.0.0_r1/core/java/android/hardware/display/VirtualDisplayConfig.java>
- Android 17 `VirtualDisplayConfig.Builder`：<https://developer.android.google.cn/reference/android/hardware/display/VirtualDisplayConfig.Builder>
- Android 17 `MediaCodecInfo.VideoCapabilities`/`PerformancePoint`：<https://developer.android.google.cn/reference/android/media/MediaCodecInfo.VideoCapabilities>、<https://developer.android.google.cn/reference/android/media/MediaCodecInfo.VideoCapabilities.PerformancePoint>
- Android 17 行为变更（`ACCESS_LOCAL_NETWORK` 等）：<https://developer.android.google.cn/about/versions/17/behavior-changes-17?hl=zh-cn>
- 本机设备数据：`/root/workspace/research/device-inventory.md`（getprop、dumpsys display、SurfaceFlinger、media codec 性能 XML）。
