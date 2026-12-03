# Lumen 投屏 / 串流技术路线研究：整屏或单应用 → 有线 / 无线

> 版本：2026-11-23
> 研究对象：Lumen（Kotlin/Compose + Shizuku/root，小米平板 HyperOS，compile/targetSdk 37 / Android 17）
> 资料口径：官方文档链接统一使用 `developer.android.google.cn`（与 `developer.android.com` 同路径；前者国内可直连，内容为同一套 Android 文档）。AOSP 源码以 `android.googlesource.com` 为准，文中另给出可访问的 GitHub 镜像。
> 标注约定：**【已实现】** = Lumen 当前代码已有；**【可复用】** = 开源项目/系统 API 可直接借用；**【需自研】** = Lumen 需要新写；**【待实测】** = 依赖本机/真机结果。

---

## 0. 结论先行（TL;DR）

1. **DP Alt Mode 与「采集编码」是两条完全不同的链路。** Lumen 现在的 USB-C → HDMI 是显示直通，不改一个像素、不压缩、零编码延迟；不要用 MediaProjection/MediaCodec 去替代它。新的网络投屏应作为**独立的第二层**加在现有 F1/F2 之上。
2. **整屏采集的最短路径**是 `MediaProjection → VirtualDisplay(AUTO_MIRROR) → MediaCodec.createInputSurface()`；编码器 surface 输入、异步取码流。H.264 作默认，HEVC 作质量档，AV1 仅在探测到硬件编码器时启用。Android 17 上必须先注册 `MediaProjection.Callback`，且一个 token 只能创建一次 VirtualDisplay。
3. **单应用投屏**有两条本质不同的路：
   - **MediaProjection 应用屏幕共享**（Android 14+，Android 17 用 `MediaProjectionConfig.Builder` 控制候选项）：用户选一个应用窗口，系统只捕获它；**没有独立应用实例**，原应用仍在主屏。
   - **Shizuku 创建 trusted virtual display（projection=null）+ `ActivityOptions.setLaunchDisplayId()`**：真正把应用启动到一块新的虚拟屏上，主屏可独立使用；这是 Lumen M4 应走的路。**Android 17 的关键约束：只要 VirtualDisplay 绑定了 MediaProjection（projection != null），`shouldOnlyMirror()` 就为 true，`canHostTasks` 强制为 false，不能承载 Activity。**
4. **有线三条路**：DP Alt Mode（直通、无损、只能接显示器）> USB ADB 隧道（scrcpy 模式，PC 接收、可 60–120fps、需要 USB 调试）≈ USB tethering/RNDIS（PC 当网卡，不需要 adb，但需用户手动开热点共享）。推荐 M1 保留 DP，M2 做 USB ADB + scrcpy 兼容。
5. **无线三条路**：scrcpy 协议（最低延迟、需 PC 接收器/局域网）> WebRTC（浏览器零安装、可过 NAT，但延迟更高、要信令）> Miracast（系统级、电视/PC 免装，但画质/延迟/可控性最差）。**DLNA 不是投屏协议**，只能推媒体文件，不适用。
6. **最省事的短期无线能力**不是自研协议，而是深链集成同作者的 **Mirror** 应用：`io.github.jqssun.displaymirror.action.OPEN_OVERVIEW`（包名 `io.github.jqssun.displaymirror`），它已经实现 AirPlay 2/1、Moonlight/Sunshine、DisplayLink，并且用 `ProjectionService` + Shizuku 虚拟屏 + MediaCodec Surface。代价是体验分裂成两个 App、依赖第三方版本。
7. **推荐落地顺序**：M1 修完现有 DP 链路的 P0（尤其 `MirrorService` 的 `MediaProjection.Callback`）→ M2 USB scrcpy 兼容 → M3 无线直连（TCP 优先、WebRTC 可选）→ M4 单应用虚拟屏。若时间紧，M1 之后先集成 Mirror 顶上无线需求，同时并行 M2。

### 0.1 现状与能力边界

| 能力 | 现状 | 判定 | 说明 |
|---|---|---|---|
| USB-C DP Alt Mode 外接屏 | F1 已实现：`DisplayManager` 枚举、`Presentation` 镜像、扩展模式启动应用、分辨率/DPI/刷新率/方向调节 | **【已实现】** | 小米平板 6 Pro 已过 G1 硬件验证；但现有实现有 `research/lumen-audit.md` 的 P0-1/P0-2/P0-3/P0-4 等问题需先修 |
| 整屏镜像到外接屏 | `MirrorService`：`MediaProjection` + `VirtualDisplay(AUTO_MIRROR)` + `Presentation` + `SurfaceView` | **【已实现，但不完整】** | 仅本地显示，不编码；未注册 `MediaProjection.Callback`，Android 14+/17 会抛 `IllegalStateException` |
| 单应用投到外接屏 | F2：root `am start --display` 启动指定 Activity | **【已实现，但脆弱】** | 依赖 root；应改为 `ActivityOptions.setLaunchDisplayId()` + Shizuku/root 回退 |
| 虚拟屏（headless，无物理屏） | 无 | **【需自研】** | 可复用 jqssun `CreateVirtualDisplay.java` 的 Shizuku + `IDisplayManager` 方案 |
| MediaCodec 编码 / 码流封装 | 无 | **【需自研】** | 可复用 scrcpy 的 `SurfaceEncoder` 设计与协议 |
| 网络权限 / 传输层 / PC 接收器 | 无（Manifest 未声明 `INTERNET`） | **【需自研 / 可复用】** | scrcpy / WebRTC / Sunshine 三条参考路线 |
| 音频采集 | 无 | **【需自研】** | `AudioPlaybackCapture`（应用内）或 `REMOTE_SUBMIX`（shell 服务） |
| Miracast 发送 | 无 | **【可复用系统】** | `MediaRouter` 选路 + `Presentation`；不能自选编码参数 |
| AirPlay / Moonlight 发送 | 无 | **【可复用第三方】** | 集成 `jqssun/android-display-mirror` 最快 |

---

## 1. 整屏采集：MediaProjection + MediaCodec（H.264/HEVC/AV1）→ Surface

### 1.1 标准链路

```
MediaProjectionManager.createScreenCaptureIntent()
        │ 用户授权（Android 14+ 可选整屏/单应用；Android 17 可配置候选项）
        ▼
MediaProjection（一次会话一个 token）
        │ registerCallback(Callback)  ← 必须在 createVirtualDisplay 之前
        ▼
VirtualDisplay.createVirtualDisplay(
    name, width, height, dpi,
    VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
    surface = encoder.createInputSurface(),   ← 编码器输入 Surface
    callback, handler)
        │ SurfaceFlinger 把默认显示（或用户选择的应用窗口）合成到该 Surface
        ▼
MediaCodec 编码器（CONFIGURE_FLAG_ENCODE + COLOR_FormatSurface）
        │ 异步 drain：输出 CSD（SPS/PPS/VPS）+ 每帧压缩数据
        ▼
传输层（scrcpy / TCP / WebRTC / 本地文件）
```

关键点：

- **`MediaProjection` token 只能使用一次**：Android 14（targetSdk U）起，同一个 `MediaProjection` 只能调用一次 `createVirtualDisplay()`；重复调用会抛 `SecurityException`。要换分辨率/换 Surface，优先 `VirtualDisplay.resize()` 或 `VirtualDisplay.setSurface()`；必须重建时只能重新申请授权（重新弹系统对话框）。官方：<https://developer.android.google.cn/reference/android/media/projection/MediaProjection>
- **必须先注册 `MediaProjection.Callback`**：targetSdk 34+ 若未注册就 `createVirtualDisplay()` 会抛 `IllegalStateException`；`onStop()` 里释放 VirtualDisplay/Surface 并更新 UI。Android 15 QPR1 起，状态栏会出现投屏提示条，锁屏会终止投屏。官方：<https://developer.android.google.cn/media/grow/media-projection>
- **前台服务**：targetSdk 34+ 必须在 Manifest 声明 `FOREGROUND_SERVICE_MEDIA_PROJECTION`，并在 Service 上声明 `android:foregroundServiceType="mediaProjection"`，然后 `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`。Lumen 的 `MirrorService` 已有这部分。
- **尺寸变化**：用 `MediaProjection.Callback.onCapturedContentResize()` 获取实际捕获区域大小，并同步 `VirtualDisplay.resize()` 与编码器/Surface；不要用 `Display.getRealMetrics()`（API 31 起已废弃）。整屏取 `WindowManager.getMaximumWindowMetrics()`。
- **旋转**：`VirtualDisplay.setRotation()` 是 API 36 新增；更稳妥的做法是旋转时重建编码会话（scrcpy 就是这样做的）。

#### 1.1.1 采集范围：整屏 vs 单应用（MediaProjection 侧）

Android 14 起系统对话框默认允许用户选择「整个屏幕」或「单个应用」；Android 17（API 37）的 `MediaProjectionConfig.Builder` 可以显式控制候选项：

```kotlin
val config = MediaProjectionConfig.Builder()
    .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY, true) // 整屏
    .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP, true)     // 单个应用
    .setInitiallySelectedSource(MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY)
    .setAudioRequested(true)                                                 // 系统弹窗出现音频开关
    .setRequesterHint("Lumen 正在投屏")
    .build()
val intent = mpm.createScreenCaptureIntent(config)
```

注意：

- `createScreenCaptureIntent()`（不带参数）在 Android 14+ 默认就是「用户选择」，所以 Lumen 若把产品文案写成「整屏复制」，必须显式用 `createConfigForDefaultDisplay()` 或 `setSourceEnabled` 只留整屏，否则用户选单应用时行为会和文案不一致。官方：<https://developer.android.google.cn/reference/android/media/projection/MediaProjectionConfig>
- `PROJECTION_SOURCE_APP` 是「单个应用」，`PROJECTION_SOURCE_APP_CONTENT` 是「应用自己提供的内容」（需要 `AppContentProjectionService`），普通投屏用不到后者。
- Android 17 新增 `setAudioRequested(true)`，让系统授权弹窗带音频开关；不设置时应用只能拿视频。

### 1.2 分辨率、帧率、码率建议

平板本机面板：**1800×2880**（11 英寸 2.8K，144Hz 档）。外接目标：**2560×1440@60**。推荐按「内容类型」而不是「屏幕标称」定参数：

| 场景 | 采集/编码尺寸 | 目标帧率 | 推荐编码器 | 建议码率 | 备注 |
|---|---|---:|---|---:|---|
| 平板整屏 · UI/文档/网页（默认） | 1800×2880 | 60 | H.264 High / HEVC Main | H.264 16–24 Mbps；HEVC 10–16 Mbps | 文字优先清晰度；60fps 足够，不必追 120/144 |
| 平板整屏 · 游戏/高刷 | 1800×2880 | 90–120（先探测；否则 60） | HEVC Main（H.264 兜底） | 25–40 Mbps | `areSizeAndRateSupported()` 通过才用；注意发热降频 |
| 平板整屏 · 低带宽/远程 | 1280×720 或 1920×1080 | 30–60 | H.264 Main | 3–8 Mbps | WebRTC 场景让拥塞控制动态调 |
| 外接屏 DP 直通（不编码） | 2560×1440 | 60（可 120/144 若屏支持） | 无 | 0 | 无损；DP Alt Mode 的带宽见 §3.1 |
| 外接屏 · 经编码串流 | 2560×1440 | 60 | H.264 High / HEVC | H.264 12–20；HEVC 8–14 Mbps | 文本边缘用高码率保；4:2:0 下小字会略糊 |
| 单应用窗口 | 窗口实际尺寸（常见 1200×1600 ~ 1800×2880） | 30–60 | H.264/HEVC | 8–16 Mbps | 只编码窗口，省带宽/电量 |
| 音频 | 48 kHz 立体声 | — | Opus / AAC-LC | 96–160 kbps（音乐 160） | Opus 20ms 帧；AAC 兼容性更好 |

参数说明：

- **不要直接把 1800×2880@144 作为默认编码参数**。5.18 MP × 144fps ≈ 746 MP/s，多数移动 SoC 的硬件编码器在这个像素率下会降频/丢帧；先 `VideoCapabilities.areSizeAndRateSupported(1800, 2880, 120.0/144.0)`，不通过就降到 90/60。外接 2560×1440@60 ≈ 221 MP/s，绝大多数硬件编码器可稳。
- **码率是「目标值」，不是保证值**：`MediaFormat.KEY_BIT_RATE` + `KEY_BITRATE_MODE`；VBR 画质更好，CBR 码率稳定。运动画面多时 VBR 峰值会冲高，Wi-Fi 场景建议 CBR 或给 VBR 留 30% 余量。
- **I 帧间隔**：直播/投屏建议 1–2 秒（`KEY_I_FRAME_INTERVAL=1~2`）；scrcpy 默认 10 秒是「省流量」取舍，不适合需要快速恢复/新接收端加入的 Lumen。接收端加入或网络恢复时用 `MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME` 强制 IDR。
- **帧率上限**：`MediaFormat.KEY_MAX_FPS_TO_ENCODER`（API 29，`"max-fps-to-encoder"`）让 surface 输入模式主动丢帧；`KEY_FRAME_RATE` 只是目标播放帧率，不一定等于实际采集帧率。`KEY_OPERATING_RATE` 用于告诉编码器「实际运行帧率」，高帧率采集/低帧率输出时有用。

### 1.3 编码器选择：H.264 / HEVC / AV1

| 编码 | 优势 | 代价 | 建议 |
|---|---|---|---|
| **H.264 (AVC)** | 兼容性最好；硬编最普遍；低延迟实现成熟 | 同画质码率最高 | **默认**；Baseline/Main 低延迟，High 提升压缩 |
| **HEVC (H.265)** | 同画质省 25–40% 码率；支持 Main10/HDR | 部分老 PC/浏览器解码弱；硬编依赖厂商 | 探测到 `isHardwareAccelerated` 且接收端支持时作为「质量档」 |
| **AV1** | 同画质最省码率；开源免专利 | Android 侧硬件编码器很少（scrcpy 文档明确「AV1 encoders are not common on current Android devices」）；软编太慢 | **仅探测到硬件 AV1 编码器时启用**；否则不要作为默认 |

选择算法（建议实现为 `EncoderSelector`）：

1. `MediaCodecList(MediaCodecList.REGULAR_CODECS)` 枚举，过滤 `isEncoder == true`、`supportedTypes` 包含目标 MIME。
2. 优先 `isHardwareAccelerated == true`；排除 `isAlias == true` 的重复项（按 `getCanonicalName()` 去重）。
3. 用 `getCapabilitiesForType(mime).videoCapabilities.areSizeAndRateSupported(w, h, fps)` 做硬性过滤；不通过就降分辨率/帧率，而不是等 `configure()` 抛错。
4. 用 `getSupportedPerformancePoints()` 的 `PerformancePoint.covers(format)` 判断厂商是否给出性能保证（可能为 null，不能当失败）。
5. 选 `profileLevels` 里能覆盖目标 profile/level 的项；**不要硬编码 profile/level**，不同厂商枚举值不同。
6. 最后 `MediaCodec.createByCodecName()` 试创建、释放做冒烟测试；失败换下一个。

### 1.4 Android 17 的 MediaCodec 能力探测

#### 1.4.1 运行时 API（推荐，结果最真实）

```kotlin
// 探测指定 MIME 的所有编码器；输出可直接落到 Lumen 的「设备能力」JSON
data class EncoderCaps(
    val name: String,
    val canonicalName: String,
    val mime: String,
    val hardware: Boolean,
    val softwareOnly: Boolean,
    val vendor: Boolean,
    val maxInstances: Int,
    val widthRange: IntRange,
    val heightRange: IntRange,
    val frameRateRange: ClosedFloatingPointRange<Double>,
    val bitrateRange: IntRange,
    val alignment: Pair<Int, Int>,
    val profileLevels: List<Pair<Int, Int>>,
)

fun probeEncoders(mime: String): List<EncoderCaps> {
    val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
    return list.codecInfos
        .filter { it.isEncoder && it.supportedTypes.contains(mime) }
        .mapNotNull { info ->
            val caps = info.getCapabilitiesForType(mime)
            val v = caps.videoCapabilities ?: return@mapNotNull null
            EncoderCaps(
                name = info.name,
                canonicalName = info.canonicalName,
                mime = mime,
                hardware = info.isHardwareAccelerated,
                softwareOnly = info.isSoftwareOnly,
                vendor = info.isVendor,
                maxInstances = caps.maxSupportedInstances,
                widthRange = v.supportedWidths.lower..v.supportedWidths.upper,
                heightRange = v.supportedHeights.lower..v.supportedHeights.upper,
                frameRateRange = v.supportedFrameRates.lower.toDouble()..v.supportedFrameRates.upper.toDouble(),
                bitrateRange = v.bitrateRange.lower..v.bitrateRange.upper,
                alignment = v.widthAlignment to v.heightAlignment,
                profileLevels = caps.profileLevels.map { it.profile to it.level },
            )
        }
}

// 关键判断：不要只看范围，要按目标尺寸+帧率判断
fun canEncode(info: MediaCodecInfo, mime: String, w: Int, h: Int, fps: Double): Boolean {
    val v = info.getCapabilitiesForType(mime).videoCapabilities ?: return false
    return v.areSizeAndRateSupported(w, h, fps)
}

// 性能保证（API 29+，可能返回 null）
fun coveredByPerformancePoint(info: MediaCodecInfo, format: MediaFormat): Boolean {
    val v = info.getCapabilitiesForType(format.getString(MediaFormat.KEY_MIME)!!)
        .videoCapabilities ?: return false
    val points = v.supportedPerformancePoints ?: return false
    return points.any { it.covers(format) }
}
```

要点：

- `MediaCodecList(ALL_CODECS)` 会包含不适合普通 buffer-to-buffer 的 codec（例如 tunneled/仅特殊输入）；生产选型用 `REGULAR_CODECS`，诊断时再用 `ALL_CODECS` 看全量。
- `MediaCodecInfo.getSecurityModel()`（API 36）可区分 `SECURITY_MODEL_SANDBOXED` / `SECURITY_MODEL_MEMORY_SAFE`，对稳定性/崩溃隔离有参考价值。
- `CodecCapabilities.getMaxSupportedInstances()` 是并发实例上限的提示；Lumen 同时开「编码 + 预览解码」时要算总实例数。
- `VideoCapabilities.getSupportedFrameRatesFor(w,h)` 给的是该尺寸下的帧率范围；`getSupportedWidthsFor(h)` / `getSupportedHeightsFor(w)` 用于交互式调整分辨率。
- `getWidthAlignment()` / `getHeightAlignment()` 是编码器要求的对齐（常见 2/4/8/16）；采集尺寸必须向上对齐，否则 configure 失败或绿边。

#### 1.4.2 dumpsys / 设备侧命令（诊断与验收）

`dumpsys media.codec` 是 Android 原生的 codec 服务转储，能看到运行时实际注册的编码器/解码器及能力，适合排查「API 探测为 null / 厂商 XML 与运行时不一致」。官方 dumpsys 使用说明：<https://developer.android.google.cn/tools/dumpsys>

```bash
# 1) 全量 codec 服务转储（重点看 encoder / video/avc / video/hevc / video/av1）
adb shell dumpsys media.codec > /tmp/media_codec.txt
grep -iE "encoder|video/avc|video/hevc|video/av1|width|height|frame|bitrate|profile|level" /tmp/media_codec.txt

# 2) 只看编码器名字
adb shell dumpsys media.codec | grep -iE "c2\.|OMX\.|encoder"

# 3) 厂商静态配置（与运行时交叉验证）
adb shell ls /vendor/etc/media_codecs*.xml /vendor/etc/media_codecs_performance*.xml
adb shell cat /vendor/etc/media_codecs*.xml
adb shell cat /vendor/etc/media_codecs_performance*.xml

# 4) 显示与 HDR
adb shell dumpsys display > /tmp/display.txt
grep -iE "mDisplayId|mBaseDisplayInfo|real|mode|hdr|canHostTasks|type|refresh" /tmp/display.txt

# 5) 音频设备/路由
adb shell dumpsys audio | grep -iE "HDMI|USB|Speaker|Devices|Active|product strategy"

# 6) USB / Wi-Fi 能力
adb shell dumpsys usb
adb shell cmd wifi status
adb shell dumpsys wifi | grep -iE "p2p|wifi direct|hotspot|5GHz|6GHz"
adb shell pm list features | grep -iE "wifi|usb|hdr"
```

注意：

- 不同 OEM 的 `dumpsys media.codec` 字段名不完全一致（Codec2 与 OMX 并存），不要写死解析；把它当「原始证据」收集，UI 只展示摘要。
- 厂商 `media_codecs*.xml` 可能被 `media_codecs_performance*.xml` 覆盖/补充；以运行时 `MediaCodecList` 为准。
- 若是 HyperOS 定制，建议同时收集 `getprop | grep -iE "media|codec|display"` 和 `dumpsys SurfaceFlinger`，便于对比。

### 1.5 低延迟 / 稳定性的 MediaFormat 模板

```kotlin
val format = MediaFormat.createVideoFormat(mime, width, height).apply {
    setInteger(MediaFormat.KEY_COLOR_FORMAT,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)  // Surface 输入必须
    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)          // 秒
    setInteger(MediaFormat.KEY_BITRATE_MODE,
        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)              // 不要 B 帧
    setInteger(MediaFormat.KEY_LATENCY, 1)                   // 编码器支持才生效
    setInteger(MediaFormat.KEY_PRIORITY, 0)                  // realtime
    setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L) // 静态画面 100ms 补帧
    // 高帧率采集、低帧率输出时：setInteger(MediaFormat.KEY_OPERATING_RATE, captureFps)
}
val codec = MediaCodec.createByCodecName(encoderName)
codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
val inputSurface = codec.createInputSurface()
codec.start()
```

运行中控制：

```kotlin
// 动态码率（网络变差时降）
codec.setParameters(Bundle().apply {
    putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, newBitrate)
})
// 新接收端加入 / 花屏恢复：请求 IDR
codec.setParameters(Bundle().apply {
    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
})
```

其他经验：

- **`KEY_REPEAT_PREVIOUS_FRAME_AFTER`** 解决「画面静止时编码器不出帧」：首次连接没有画面、快速运动后最后一帧质量差。scrcpy 默认 100ms，可参考。
- **`KEY_LATENCY`** 的值是「编码器最多缓存多少帧」，不是所有编码器都支持；configure 后检查 output format 里该键是否保留。若不支持，改用 `KEY_MAX_B_FRAMES=0` + 实时 priority。
- **`KEY_LOW_LATENCY` 只适用于解码器**，不要误设到编码器。
- **Surface 输入不要用 `queueInputBuffer`**：`createInputSurface()` 后由系统图形栈直接送帧，CPU 零拷贝；只有 buffer 输入（如摄像头 YUV）才手动 queue。
- **编码器重启**：分辨率/旋转/码率模式变化时，`stop()/reset()` 会销毁 input surface；此时先 `virtualDisplay.setSurface(newSurface)` 或重建 VirtualDisplay，避免黑屏。

### 1.6 HDR / 10-bit（需实测）

- 先探测显示：`Display.getHdrCapabilities().getSupportedHdrTypes()`（HDR10、HLG、Dolby Vision 等，API 24+）和 `Display.getMode()` 的 HDR 类型。
- 再探测编码器：`CodecCapabilities.profileLevels` 里找 HEVC `Main10` / AV1 `Main10`；`VideoCapabilities` 的 `getSupportedColorFormats` 里找 10-bit 格式（如 `COLOR_FormatYUVP010`，API 33+）。
- 编码参数：`KEY_COLOR_STANDARD=COLOR_STANDARD_BT2020`、`KEY_COLOR_TRANSFER=COLOR_TRANSFER_ST2084`（HDR10）或 `COLOR_TRANSFER_HLG`、`KEY_COLOR_RANGE=COLOR_RANGE_LIMITED`；HDR10+ 可用 `KEY_HDR10_PLUS_INFO`。
- **MediaProjection 的 HDR 捕获不保证**：不同 OEM 可能先 tone-map 到 SDR；DP 直通时 HDR 由显示链路决定。建议先做「SDR 默认 + HDR 可选」的开关，并用测试视频验证，不要默认开启。

---

## 2. 单应用：VirtualDisplay + `setLaunchDisplayId` / `IActivityTaskManager` via Shizuku

### 2.1 方案 A：MediaProjection 应用屏幕共享（Android 14+，无需 Shizuku）

链路：`createScreenCaptureIntent()` → 用户在系统 UI 里选「单个应用」→ `MediaProjection.createVirtualDisplay(AUTO_MIRROR, encoderSurface)` → 系统只把所选应用窗口合成到 surface。

优点：

- **不需要 Shizuku/root**；系统原生能力，隐私边界清晰（状态栏会提示）。
- Android 14+ 默认支持；Android 17 可以 `MediaProjectionConfig.Builder` 预置候选项/隐藏音频开关。
- 适合「我只想把某个 App 投出去，主屏还要干别的」的隐私场景。

限制：

- **每次开始都要系统授权弹窗**；用户必须选应用。
- **只有一个应用窗口的镜像，不是独立实例**：被投出去的应用仍在主屏运行，输入仍在本机；不能在外接/PC 上单独操作它（除非另做输入注入）。
- 应用窗口大小变化会触发 `onCapturedContentResize()`，需要同步 VirtualDisplay/编码器尺寸；缩放时可能出现黑边。
- 不能捕获系统 UI（状态栏/导航栏/通知）——这是优点也是限制；某些 DRM/安全窗口会黑屏。

### 2.2 方案 B：Shizuku 创建 trusted virtual display + 启动应用（Lumen M4 推荐）

核心：**不绑定 MediaProjection**，由 shell（Shizuku）调用隐藏的 `IDisplayManager.createVirtualDisplay()` 创建一块「受信任、自有内容」的虚拟屏，surface 直接给 MediaCodec 输入；然后用 `ActivityOptions.setLaunchDisplayId()` 把目标应用启动到这块屏上。

```java
// 伪代码：Shizuku 以 shell uid 调用 IDisplayManager
IDisplayManager dm = IDisplayManager.Stub.asInterface(
        new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display")));

int flags = VIRTUAL_DISPLAY_FLAG_PUBLIC
        | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        | VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
        | VIRTUAL_DISPLAY_FLAG_TRUSTED
        | VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
        | VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
        | VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED
        | VIRTUAL_DISPLAY_FLAG_DEVICE_DISPLAY_GROUP; // Android 14+

VirtualDisplayConfig config = new VirtualDisplayConfig.Builder(
        "lumen-app", width, height, dpi)
        .setSurface(encoderInputSurface)
        .setFlags(flags)
        // .setRequestedRefreshRate(60f) // 可选；部分面板设了会黑屏，见下
        .build();

int displayId = dm.createVirtualDisplay(config, callback,
        null /* projection = null，关键 */, "com.android.shell");

// 启动应用到虚拟屏
Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
ActivityOptions opts = ActivityOptions.makeBasic();
opts.setLaunchDisplayId(displayId);
context.startActivity(launch, opts.toBundle());
```

要点：

- **以上是隐藏 API 伪代码**：`VirtualDisplayConfig`、`IDisplayManager`、`VIRTUAL_DISPLAY_FLAG_TRUSTED/...` 都不在 public SDK 中，需 Lumen 的 `hidden-api-stub` 编译，并在 Shizuku shell 进程中执行（应用进程直接反射会被 hidden API 策略拦截）。
- **`projection = null` 是 Android 17 能承载任务的前提**。AOSP Android 17 的 `VirtualDisplayAdapter.shouldOnlyMirror()` 只判断 `mProjection != null`；为 true 时 `LogicalDisplay.validateCanHostTasksLocked()` 直接返回 false，`DisplayInfo.canHostTasks=false`（该字段为 `@hide`，Lumen 通过 `dumpsys display` 解析或 Shizuku/反射读取），`setLaunchDisplayId` 启动的 Activity 会被系统拒绝/落到默认屏。参见 AOSP 源码（`VirtualDisplayAdapter.java`、`LogicalDisplay.java`）：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/display/VirtualDisplayAdapter.java>（GitHub 镜像：<https://github.com/GrapheneOS/platform_frameworks_base/blob/17/services/core/java/com/android/server/display/VirtualDisplayAdapter.java>）
- **`TRUSTED` / `OWN_DISPLAY_GROUP` / `DEVICE_DISPLAY_GROUP` 是 `@hide` 常量**（值分别为 `1<<10`、`1<<11`、`1<<15`），只能通过 shell 权限的 `IDisplayManager` 使用。Lumen 的 hidden-api-stub 已经具备同类做法；jqssun 的实现可直接参考（`app/src/main/java/io/github/jqssun/displayextend/job/CreateVirtualDisplay.java`）。
- **`DisplayFlags.auto()` 的成熟组合**（jqssun 在 Android 13/14 上验证）：`PUBLIC | SUPPORTS_TOUCH | TRUSTED | SHOULD_SHOW_SYSTEM_DECORATIONS | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED | TOUCH_FEEDBACK_DISABLED`，Android 14+ 再加 `DEVICE_DISPLAY_GROUP`。是否需要 `PRESENTATION` 取决于是否作为演示屏；Lumen 编码场景可以不设，避免系统把它当外接演示屏做额外处理。
- **`setRequestedRefreshRate` 慎用**：Android 14+ 的 `VirtualDisplayConfig.Builder` 支持设置刷新率，但 jqssun 在 Mirror 的实现中明确注释「不设 refresh rate，因为某些面板上 SurfaceFlinger 合成相位对不上会导致黑屏」。建议把「自定义刷新率」做成实验选项：先不设（跟随物理屏），需要时再试 60/120 等物理刷新率的约数。
- **应用启动回退**：优先 `ActivityOptions.setLaunchDisplayId()`（应用进程内，无需 root）；如果 HyperOS 拦截，再回退 Shizuku `IActivityTaskManager.startActivity` 或 root `am start --display`。启动后校验 `canHostTasks == true`（`dumpsys display`/反射）且 `displayId` 一致，不能只看 `am start` 返回 0。
- **输入路由**：虚拟屏上的应用要能用键鼠/触摸，需要 `InputManager.setInputDeviceAssociation` / `addUniqueIdAssociationByDescriptor`（Lumen `InputRouter` 已有类似能力），或让 Extend 的虚拟触控板方案处理。M4 可先只投屏不交互，后续再补。

### 2.3 两条单应用路线对比

| 维度 | MediaProjection 应用共享 | Shizuku 虚拟屏 + 启动应用 |
|---|---|---|
| 需要权限 | 每次 MediaProjection 系统弹窗 | 一次性 Shizuku 授权（Lumen 已有） |
| 是否独立应用实例 | 否，原应用仍在主屏 | **是**，新任务运行在虚拟屏 |
| 主屏是否可独立使用 | 是 | 是 |
| 是否能在外接/PC 上操作应用 | 需额外输入注入 | 可配合输入路由/虚拟触控板 |
| 音频捕获 | `AudioPlaybackCapture` 按 UID/usage | 同左；或 shell `REMOTE_SUBMIX` 整机 |
| 兼容性 | Android 14+；OEM 可能裁剪应用选择 | Android 8+ + Shizuku；Android 13/14 flags 有差异 |
| Android 17 关键约束 | projection-backed → 仅镜像、canHostTasks=false | projection=null + TRUSTED → 可承载任务 |
| 适用 | 隐私单应用投屏、无 Shizuku 设备 | Lumen F2/M4 的主路线 |

---

## 3. 有线方案：DP Alt Mode / USB ADB 隧道 / USB Tethering(RNDIS)

### 3.1 USB-C DP Alt Mode（Lumen 当前路线）

原理：USB-C 连接器把部分高速差分对切换为 DisplayPort 通道（DP Alt Mode），Android 的显示子系统直接把 framebuffer 扫描输出到外部显示器；系统通过 `DisplayManager` 看到一块 `TYPE_EXTERNAL` 显示，`Display.FLAG_PRESENTATION` 置位。

- 优点：**零编码、零压缩、零网络延迟**；原生分辨率/刷新率/HDR/色深；不占 CPU/GPU 编码资源；支持扩展桌面（启动应用到外接屏）和镜像（Presentation）。
- 缺点：**只能接显示器/电视/采集卡**，不能直接接 PC 当接收端（除非采集卡）；受 USB-C 线材、扩展坞、DP 版本限制；不同设备 DP Alt Mode 支持差异大（Lumen 在小米平板 6 Pro 已验证）。
- 带宽参考：DP 1.4 HBR3 4 lane 约 25.92 Gbps 有效载荷，配合 DSC 可覆盖 4K120 HDR；2560×1440@60 只需约 6.7 Gbps（CVT-RB），余量充足。VESA 资料：<https://www.displayport.org/displayport-over-usb-c/>
- 对 Lumen 的意义：**M1 不动这条链路**；只修现有代码的 P0（MediaProjection Callback、`WRITE_SECURE_SETTINGS`、模式切换路径、`Presentation` 尺寸取外接屏而非 Service 的 `displayMetrics`）并补热插拔监听、读回校验。
- 注意：`setForcedDisplaySize` 改的是逻辑尺寸/密度，不是 HDMI 物理时序；真正改外接屏分辨率/刷新率应走 `Display.Mode` / `IDisplayManager.setUserPreferredDisplayMode`，且 HyperOS 上 shell 路径可能不生效（见审计 P0-2/P0-3）。

### 3.2 USB ADB 隧道（scrcpy 模式）

拓扑：

```
PC scrcpy/receiver
   │ adb server（USB）
   ▼
Android adbd（USB 调试）
   │ shell uid
   ▼
app_process 启动的 server（Kotlin/Java dex）
   │ MediaCodec 编码 → LocalServerSocket("scrcpy"/"scrcpy_<scid>")
   ▼
adb forward tcp:27183 localabstract:scrcpy_<scid>
   ▼
PC 端读取 3 个 socket（video/audio/control），FFmpeg 解码 + SDL 显示
```

- 关键点：**scrcpy server 以 shell 身份运行**，所以它能做普通 App 做不到的事：创建/镜像显示（`DisplayManager.createVirtualDisplay` 隐藏重载）、`REMOTE_SUBMIX` 音频、`InputManager.injectInputEvent` 注入按键/触摸。Lumen 已有 Shizuku，可用 `Shizuku.newProcess()` 以 shell 启动自己的 `app_process` server，**不必依赖 PC 端 adb 来启动 server**；PC 端只需 `adb forward` + 接收。
- 优点：USB 2.0 理论 480 Mbps、实测 30–40 MB/s；USB 3 更高；延迟低（编码 + USB + 解码通常 30–60ms）；不受 Wi-Fi 干扰；不需要 root。
- 缺点：需要用户开启开发者选项/USB 调试并在 PC 装 adb/驱动；Windows 可能需要 OEM 驱动；线材/口版本影响带宽；PC 端要装接收器。
- 适用：M2 的主路线。Lumen 可实现 **scrcpy 协议兼容的 server**，PC 端直接用 scrcpy 客户端（或其协议库）接收；也可自带轻量接收器。

### 3.3 USB Tethering / RNDIS 网络

原理：Android 开启「USB 网络共享」后，USB 口枚举为 RNDIS（Windows）或 CDC-ECM（Linux/macOS）网卡，PC 通过 DHCP 拿到地址，手机侧做 NAT；Lumen 在手机上监听 TCP 端口，PC 通过 USB 虚拟网卡直连。

- 优点：**不需要 adb/开发者选项**；PC 把手机当网卡，TCP/UDP 直接跑；延迟接近本地网络（USB 2.0 数百 Mbps）；适合「插上就能用」的消费级体验。
- 缺点：**第三方 App 没有公开 API 直接开启 USB tethering**（`TetheringManager` 是 @SystemApi，需要 `TETHER_PRIVILEGED`）；只能 `Intent(Settings.ACTION_TETHER_SETTINGS)` 引导用户手动开；Windows 可能需要 RNDIS 驱动；部分运营商/ROM 限制；手机侧 IP 段因 OEM 而异（常见 192.168.42.x，但不要写死）。
- 对 Lumen：作为 M2 的「无 adb 备选」或 M3 的「无路由器直连」补充。启动前检测 `Settings.ACTION_TETHER_SETTINGS` 可解析性，并给出一键跳转 + 图文引导；连接后通过 `NetworkInterface`/`ConnectivityManager` 找 USB 网卡地址，或用 mDNS 发现。

### 3.4 有线路线对比

| 维度 | DP Alt Mode | USB ADB 隧道（scrcpy） | USB Tethering / RNDIS |
|---|---|---|---|
| 接收端 | 显示器/电视/采集卡 | PC（adb） | PC（USB 网卡） |
| 延迟 | ≈0（直通） | 30–60ms | 30–70ms（编码+USB 网络） |
| 画质 | 无损原生 | 近无损（高码率） | 近无损（高码率） |
| 分辨率/刷新率 | 受 DP 带宽/显示器能力 | 编码参数可控 | 编码参数可控 |
| 需要 root/Shizuku | 否（改参数需） | server 启动可用 Shizuku；PC 侧 adb | 否 |
| 需要用户操作 | 插线/选模式 | 开 USB 调试 + 授权 | 开 USB 网络共享 |
| 主要风险 | 设备/线材兼容 | 驱动/adb 配置、协议维护 | ROM 限制、RNDIS 驱动 |
| Lumen 定位 | **M1 保留** | **M2 主路线** | M2/M3 备选 |

---

## 4. 无线方案：scrcpy 协议 / WebRTC / Miracast / DLNA

### 4.1 scrcpy 协议（adb over TCP / 直连 TCP）

#### 4.1.1 协议本质

scrcpy 是「设备端 server + PC 端 client」：

- **server**：Java dex，`app_process` 以 shell 运行；采集屏幕 → MediaCodec 编码 → 写 socket。
- **client**：C（SDL + FFmpeg）读取裸流、解码、显示、注入控制。
- **三个 socket**：video / audio / control（可关掉任意一个，但不能全关）；control 双向，用于键鼠/剪贴板。
- **视频包格式**（scrcpy 4.0 `doc/develop.md`）：video socket 先发 codec id（`u32`）；每次捕获会话（如旋转）发一个 12 字节 **session packet**（宽/高）；随后每个 media packet 带 12 字节 **frame header**：`media packet flag (u1) + config packet flag (u1) + key frame flag (u1) + PTS (u61) + packet size (u32)`；首 socket 还可能有 dummy byte 与 64 字节设备名元数据（取决于 tunnel/参数）。
- 官方开发文档：<https://github.com/Genymobile/scrcpy/blob/master/doc/develop.md>

#### 4.1.2 端口与「直连 TCP 27183/1234」的正确理解

- **27183** 是 scrcpy 在 **PC 本地**做 `adb forward` 时使用的默认本地端口（`--port` 可改），不是设备端固定端口，也不是 Wi-Fi 协议端口。设备端是 `localabstract:scrcpy_<scid>` 抽象 Unix socket。
- **1234** 只是 scrcpy 文档/`rtstreamer` 示例里的 `--tunnel-port=1234` 或手工 `adb forward tcp:1234 ...` 的示例值，**不是协议默认端口**。不要把 1234 写进产品默认配置。
- **ADB over TCP**：`adb tcpip 5555`（或 Android 11+ 无线调试配对）→ `adb connect <手机IP>:5555` → 之后与 USB 完全相同的 `adb forward` + scrcpy 协议。官方：<https://developer.android.google.cn/tools/adb>
- **纯直连 TCP（不经过 adb）**：上游 scrcpy server 使用 `LocalServerSocket`（抽象 socket），不能直接监听 TCP；要实现「手机开热点/同一 Wi-Fi，PC 直接连 `IP:27183`」需要：
  - 自研 server（Lumen）用 `ServerSocket(27183)` 并复用 scrcpy 的包格式；或
  - 在手机侧加一个 TCP→LocalSocket 的代理（需 shell/Shizuku 权限）；或
  - PC 端仍用 adb forward（推荐 M2 的稳妥方案）。
- 结论：**M2 先做 adb 隧道（USB/无线调试都可）**；M3 再做纯 TCP 直连的自研 server/receiver，端口默认 27183（可配置），mDNS 服务名 `_lumen._tcp`。

#### 4.1.3 延迟/画质

- 局域网 Wi-Fi 5/6：端到端约 50–100ms（编码 10–20ms + 网络 5–20ms + 解码 10–20ms + 显示 1–2 帧）；2.4GHz 或拥塞时明显变差。
- 画质由码率/分辨率决定：1080p60 用 6–12 Mbps 已很好；2560×1440@60 建议 12–20 Mbps；文本场景优先高码率而非高帧率。
- scrcpy 的默认行为是「只有画面变化才出帧」，静止时省带宽；用 `KEY_REPEAT_PREVIOUS_FRAME_AFTER` 避免首帧/静止后画面缺失（scrcpy 已内置）。

### 4.2 WebRTC（DataChannel / MediaStream）

架构：

```
Android Lumen
  MediaProjection → ScreenCapturerAndroid（SurfaceTexture）
  → PeerConnectionFactory
      ├─ VideoSource → VideoTrack（H.264/VP8/VP9/AV1，硬件编码优先）
      ├─ AudioSource（AudioPlaybackCapture / 麦克风）
      └─ DataChannel（控制/输入/剪贴板，可选）
  ← ICE/STUN/TURN、DTLS-SRTP、NACK/FEC、拥塞控制 →
PC/浏览器 Receiver（Chrome/Edge 原生支持，无需安装）
```

关键 API/库：

- `org.webrtc.ScreenCapturerAndroid`（MediaProjection + SurfaceTexture 采集）：<https://github.com/webrtc-sdk/webrtc/blob/main/sdk/android/api/org/webrtc/ScreenCapturerAndroid.java>
- `HardwareVideoEncoderFactory`（优先硬件 MediaCodec，失败回退软编）：<https://github.com/webrtc-sdk/webrtc/blob/main/sdk/android/api/org/webrtc/HardwareVideoEncoderFactory.java>
- Android 预编译 AAR：`io.github.webrtc-sdk:android`（<https://github.com/webrtc-sdk/webrtc>）
- 官方 WebRTC：<https://webrtc.org/>、源码 <https://webrtc.googlesource.com/src/>

优点：

- **浏览器零安装**：PC 打开一个网页就能看；跨平台。
- **自带拥塞控制/自适应码率/NACK/FEC/加密**，适合公网/弱网；支持 DataChannel 做控制通道。
- 硬件编解码通过 MediaCodec 工厂，性能可接受。

缺点：

- **延迟通常高于 scrcpy**：默认 jitter buffer + 拥塞控制，局域网约 100–250ms；调优（`playoutDelayHint=0`、减少 jitter buffer、关闭音频）可到 60–120ms，但仍不如 scrcpy。
- **需要信令服务器**（WebSocket/HTTP）交换 SDP/ICE；公网需要 STUN/TURN。
- **库体积大**（AAR 约 10–20MB/ABI），初始化/线程模型复杂；与 Lumen 现有轻量架构差异大。
- 屏幕共享的 `MediaProjection` 生命周期与 Android 14+ 单次 token 限制同样适用；WebRTC 的 `ScreenCapturerAndroid` 内部会创建 VirtualDisplay，不能再外部复用同一个 token。

适用：**M3 的可选传输**，尤其是「PC 不想装客户端」「需要过公网/NAT」；不建议作为局域网首选。

### 4.3 Miracast（Wi-Fi Display：MediaRouter / RemoteDisplay / DisplayManager）

原理：Wi-Fi Display（Miracast）由 Wi-Fi Direct（P2P）建立链路，RTSP 协商，MPEG2-TS 承载 H.264 视频；Android 系统设置里的「投屏/无线显示」就是这套。发送端编码/封装由系统完成，应用只能「选路」和「在已连接的 Wi-Fi display 上显示 Presentation」。

应用可用的公开路径：

1. `MediaRouter` + `ROUTE_TYPE_LIVE_VIDEO`：
   - `MediaRouter.getInstance(context).addCallback(selector, callback, CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)` 主动扫描（Wi-Fi display 路由只有主动扫描才可见）。
   - `selectRoute(ROUTE_TYPE_LIVE_VIDEO, route)` 选择路由；系统负责建立 Wi-Fi Direct/RTSP 连接并创建显示。
   - `route.getPresentationDisplay()` 拿到 `Display`，用 `Presentation` 显示自定义内容；不设置时系统镜像主屏。
   - 官方：<https://developer.android.google.cn/reference/android/media/MediaRouter>
2. `DisplayManager.DISPLAY_CATEGORY_PRESENTATION`：连接成功后 Wi-Fi display 会作为 presentation display 出现；官方说明该分类包含「external or wireless displays」：<https://developer.android.google.cn/reference/android/hardware/display/DisplayManager>
3. `android.media.RemoteDisplay`：**系统内部 @hide 类**，仅是 media server 的 Wi-Fi display 监听封装，第三方应用不可用；不要在产品代码里依赖。AOSP 源码：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/RemoteDisplay.java>

限制：

- 分辨率/码率/编码参数由系统/Wi-Fi Display 协商决定，应用不可控；常见 1080p30/60，低码率，运动画面块效应明显。
- 延迟通常 100ms–1s（取决于电视/接收器），不适合游戏/实时操作。
- 需要接收端支持 Miracast：电视通常支持；Windows 需安装「无线显示器」可选功能；macOS 不支持（AirPlay 是另一套）。
- DRM/HDCP 内容可能被阻止或黑屏；Wi-Fi Direct 信道受干扰；部分 OEM 在系统 UI 里隐藏「无线显示」入口。
- 应用无法自定义「虚拟屏分辨率/刷新率」；`Presentation` 只能适配已协商的显示。

适用：**零安装兼容兜底**（电视/Windows 无线显示器），不作为 Lumen 主推的「高画质低延迟」方案。

### 4.4 DLNA 为什么不适用

DLNA/UPnP AV 是「媒体文件发现 + 播放」协议：它把 MP4/JPEG/MP3 等**文件 URL** 推给渲染器（电视），由电视自行拉流播放；不传输实时屏幕帧，不携带触摸/键鼠输入，不支持窗口级采集，也不能保证低延迟。可用于「把一段录好的视频投到电视」，**不能用于投屏/扩展显示**。Lumen 不应在投屏功能里实现 DLNA。

### 4.5 无线路线对比

| 维度 | scrcpy 协议（adb TCP / 直连 TCP） | WebRTC | Miracast |
|---|---|---|---|
| 接收端 | PC（scrcpy/自研） | 浏览器/PC（零安装） | 电视/Windows 无线显示 |
| 典型延迟 | 50–100ms（局域网） | 100–250ms（可调至 60–120ms） | 100ms–1s |
| 画质/可控性 | 高；分辨率/码率/帧率/编码全可控 | 中高；自适应码率，弱网优先流畅 | 低；系统协商，通常 1080p30/60 |
| 网络要求 | 同一 LAN / adb | LAN 或公网（STUN/TURN） | Wi-Fi Direct（无需路由器） |
| 需要 PC 装软件 | 是（scrcpy 或 Lumen 接收器） | 否（浏览器） | 接收端支持 Miracast |
| 开发成本 | 中（协议+server+receiver；可复用 scrcpy） | 高（WebRTC 集成+信令） | 低（MediaRouter/Presentation） |
| 许可/维护 | scrcpy GPL-3.0，与 Lumen 兼容 | WebRTC BSD | 系统 API |
| 推荐场景 | **M2/M3 主路线** | 公网/浏览器可选 | 零安装兜底 |

---

## 5. 开源参考与可复用模块

| 项目 | 链接 / 许可 | 关键模块 | 可复用什么 | 备注 |
|---|---|---|---|---|
| **Genymobile/scrcpy** | <https://github.com/Genymobile/scrcpy> · GPL-3.0-or-later | `server/src/main/java/com/genymobile/scrcpy/video/SurfaceEncoder.java`（MediaCodec surface 编码）、`ScreenCapture.java`（镜像现有显示）、`NewDisplayCapture.java`（创建新虚拟屏）、`wrappers/DisplayManager.java`（隐藏 createVirtualDisplay 反射）、`device/DesktopConnection.java`（三 socket/协议）、`app/src/decoder.c`（FFmpeg 解码） | **协议设计、编码参数、虚拟屏创建、client 解码/输入注入** | 与 Lumen 同为 GPL-3.0，法律上可直接复用；注意保留版权/许可 |
| **rom1v/scrcpy**（作者个人仓库/镜像） | <https://github.com/rom1v/scrcpy> | 与上游同源 | 作者博客/协议说明 | 上游主仓库是 `Genymobile/scrcpy`；`rom1v/scrcpy` 为作者个人镜像，开发以主仓库为准 |
| **rom1v/CheckVideoCodecs** | <https://github.com/rom1v/CheckVideoCodecs> | `app/src/main/java/com/rom1v/checkvideocodecs/Main.java` | **MediaCodecList/CodecCapabilities 探测样例**（打印 encoder、profile/level、码率、帧率、宽高、alignment） | 很小的命令行 App，适合抄成 Lumen 的 `CapabilityProbe` |
| **rom1v/rtstreamer** | <https://github.com/rom1v/rtstreamer> | `src/` | **把 scrcpy 裸流按 TCP 重放的调试工具** | 用于调试 PC 接收器；README 里的 `tcp:1234` 只是示例 |
| **rom1v/sndcpy** | <https://github.com/rom1v/sndcpy> | — | Android 音频转发 PoC（scrcpy 作者的音频实验） | 可作为音频采集参考，不是完整投屏 |
| **Moonlight Android** | <https://github.com/moonlight-stream/moonlight-android> · GPL-3.0 | `moonlight-common-c` 子模块、`app/src/main/java/com/limelight/` | **GameStream/RTSP/RTP/ENet 协议客户端、低延迟解码/渲染** | PC/Android 客户端；不是发送端 |
| **Sunshine** | <https://github.com/LizardByte/Sunshine> · GPL-3.0 | `src/`（capture/encode/network）、`src/nvhttp.cpp`（配对/HTTPS）、`src/rtsp.cpp`、`src/stream.cpp` | **低延迟串流主机架构、H.264/HEVC/AV1/HDR、硬件编码抽象、配对** | 主机端 C++；直接移植到 Android 成本高，见 jqssun 的嵌入方式 |
| **jqssun/android-display-extend** | <https://github.com/jqssun/android-display-extend> · GPL-3.0 | `app/src/main/java/io/github/jqssun/displayextend/job/CreateVirtualDisplay.java`、`DisplayFlags.java`、`PresentManagedVirtualDisplay.java`、`MirrorIntegrationHelper.java` | **Shizuku 创建 trusted 虚拟屏、ActivityOptions.setLaunchDisplayId、显示参数/输入路由、深链 Mirror** | 与 Lumen 最接近的参考实现；Lumen 已有同源思路 |
| **jqssun/android-display-mirror** | <https://github.com/jqssun/android-display-mirror> · GPL-3.0 | `ProjectionService.java`（MediaProjection 生命周期）、`job/CreateVirtualDisplay.java`（projection=null 的 trusted own-content 虚拟屏）、`sunshine/SunshineServer.java` + `sunshine/ProjectViaSunshine.java`（内置 Sunshine native server + MediaCodec surface）、`airplay/AirPlayService.java` + `airplay/AirPlayEncoder.java`（AirPlay 发送端） | **AirPlay 2/1、Moonlight/Sunshine、DisplayLink 的现成实现；虚拟屏 + 编码 + 音频的完整参考；Manifest 权限清单** | 已支持 Android 17 的 `ACCESS_LOCAL_NETWORK` 运行时权限；是最省事的「集成」候选 |
| **Google WebRTC / webrtc-sdk** | <https://webrtc.org/> · <https://webrtc.googlesource.com/src/> · <https://github.com/webrtc-sdk/webrtc> · BSD-3 | `sdk/android/api/org/webrtc/ScreenCapturerAndroid.java`、`HardwareVideoEncoderFactory.java`、`PeerConnectionFactory`、`DataChannel` | **浏览器/PC 零安装接收、NAT 穿透、拥塞控制、硬件编解码** | AAR 较大；需要信令服务 |
| **Shizuku / Shizuku-API** | <https://github.com/RikkaApps/Shizuku> · <https://github.com/RikkaApps/Shizuku-API> | `Shizuku.newProcess()`、`ShizukuBinderWrapper`、`SystemServiceHelper` | **以 shell uid 启动 app_process server、调用隐藏系统服务** | Lumen 已集成 13.1.5；注意版本兼容（审计 P2-12） |

补充（Lead 指定的本地参考 `android-display-mirror` 关键实现）：

- `job/CreateVirtualDisplay.java`：Shizuku 调 `IDisplayManager.createVirtualDisplay(config, callback, projection, "com.android.shell")`；默认 `projection=null`，配合 `TRUSTED/OWN_CONTENT_ONLY/...` flags 创建可承载 App 的 trusted 自有内容虚拟屏；只有 `Pref.getMirrorOnly()` 时才传 MediaProjection（Android 17 上此时只能镜像）。
- `ProjectionService.java`：`MediaProjectionManager.getMediaProjection()` 后必须 `registerCallback(new MediaProjection.Callback(){ onStop() })`，并在 `onStop()` 释放 VirtualDisplay/Surface；这是 Android 14+ 的强制契约。
- `sunshine/SunshineServer.java` + `sunshine/ProjectViaSunshine.java`：JNI `loadLibrary("sunshine")`，native 侧创建 MediaCodec Surface 并回调 `createVirtualDisplay(session,w,h,fps,packetDuration,Surface,shouldMute)`；`ProjectViaSunshine` 先走 `CreateVirtualDisplay.createForStream()`，默认 Shizuku + trusted display 时 `projection=null` 直接创建自有内容虚拟屏（无需 MediaProjection），只有 `streamMirrors()`（mirror-only/无 Shizuku/非 trusted）时才申请 MediaProjection 并退回投影虚拟屏。
- `airplay/AirPlayService.java` + `airplay/AirPlayEncoder.java`：jmdns 发现 + airplaylib 会话；AVC 编码用 `KEY_LOW_LATENCY=1`、`KEY_MAX_B_FRAMES=0`，码率约 4/8 Mbps。
- `AndroidManifest.xml` 关键权限：`INTERNET`、`ACCESS_LOCAL_NETWORK`（Android 17 运行时权限）、`RECORD_AUDIO`、`FOREGROUND_SERVICE_MEDIA_PROJECTION`；MainActivity 运行时请求 `RECORD_AUDIO` + `ACCESS_LOCAL_NETWORK`。

补充：`android-display-mirror` 的 README 明确写了支持 AirPlay 2（modern）/AirPlay 1（legacy）、Moonlight/Sunshine、DisplayLink；其 `app/src/main/cpp/` 内嵌了 Sunshine 的 native 源码（base port 47989）。这说明「Android 平板作为 Sunshine 主机」可行，但需要 NDK 构建、按 ABI 打包几十 MB 的 `.so`，并处理配对/证书/端口（47989 等）。对 Lumen 来说，**直接集成 Mirror 比自己移植 Sunshine 更划算**（见 §6.4）。

---

## 6. 推荐架构与分阶段路线

### 6.1 总体架构

```
┌───────────────────────────── Lumen（Android 平板） ─────────────────────────────┐
│                                                                                  │
│  UI / SessionController（Compose）                                                │
│    │  选择：整屏 | 单应用 | 扩展屏；有线 | 无线；分辨率/刷新率/码率                 │
│    ▼                                                                             │
│  CaptureSource 接口                                                               │
│    ├─ ScreenProjectionSource：MediaProjection + VirtualDisplay(AUTO_MIRROR)        │
│    ├─ AppDisplaySource：Shizuku trusted VirtualDisplay(projection=null) + 启动应用  │
│    └─ PhysicalMirrorSource：DisplayManager 隐藏 mirror(displayId)（可选）           │
│         │ 输出 Surface                                                            │
│         ▼                                                                         │
│  EncoderPipeline（MediaCodec，Surface 输入，异步 drain）                            │
│    ├─ EncoderSelector（H.264/HEVC/AV1 + 硬件优先 + 能力校验）                       │
│    ├─ 码率/帧率/IDR 控制、动态码率、HDR 开关                                        │
│    └─ AudioPipeline（AudioPlaybackCapture → Opus/AAC）                             │
│         │ 压缩帧（CSD + 帧 + PTS）                                                 │
│         ▼                                                                         │
│  Transport 接口                                                                    │
│    ├─ LocalPresentationTransport（M1：直接 Presentation 到 DP 外接屏）              │
│    ├─ ScrcpyTransport（M2：adb forward / LocalSocket 兼容）                         │
│    ├─ DirectTcpTransport（M3：ServerSocket 27183 + mDNS）                          │
│    └─ WebRtcTransport（M3+：PeerConnection + DataChannel）                         │
│                                                                                  │
│  CapabilityRepository（codec/display/audio/Wi-Fi/USB 探测缓存）                     │
└──────────────────────────────────────────────────────────────────────────────────┘
                │ USB / Wi-Fi / DP
                ▼
┌───────────────────────────── 接收端（可选） ─────────────────────────────────────┐
│  M1：外接显示器（DP Alt Mode，无需接收软件）                                        │
│  M2：PC scrcpy 客户端 / Lumen 自研接收器（FFmpeg/SDL 或 Qt）                        │
│  M3：PC 浏览器（WebRTC）/ Lumen 接收器 / 电视 Miracast                              │
│  M4：同上 + 虚拟屏单应用输入回传（可选）                                             │
└──────────────────────────────────────────────────────────────────────────────────┘
```

设计原则：

- **采集源与传输解耦**：`CaptureSource` 只负责「把内容渲染到一个 Surface」；`EncoderPipeline` 只负责「Surface → 码流」；`Transport` 只负责「码流 → 对端」。这样整屏/单应用/物理屏镜像可以共享同一条编码/传输链路。
- **能力驱动，不写死参数**：启动前用 `CapabilityRepository` 探测并选 profile；UI 只展示「设备支持」的分辨率/帧率/编码器组合。
- **失败可回退**：硬件编码失败 → 软编/降分辨率；虚拟屏创建失败 → MediaProjection 应用共享/PhysicalMirror；Wi-Fi 直连失败 → adb 隧道/热点；WebRTC 失败 → TCP。
- **生命周安全**：MediaProjection callback、VirtualDisplay release、编码器 stop/release、Surface release 必须成对；锁屏/切换用户/旋转要可恢复。

### 6.2 关键接口（建议）

```kotlin
interface CaptureSource {
    fun start(target: Surface, config: CaptureConfig): CaptureSession
    fun stop()
}

data class CaptureConfig(
    val width: Int, val height: Int, val dpi: Int,
    val refreshRate: Float?,        // null = 跟随
    val mode: Mode,                 // FULL_SCREEN / APP_WINDOW / APP_DISPLAY / PHYSICAL_MIRROR
    val packageName: String? = null // APP_DISPLAY/APP_WINDOW 时
)

interface EncoderPipeline {
    fun configure(format: VideoFormat, encoderName: String?)
    fun start(inputSurface: Surface)
    fun requestSyncFrame()
    fun updateBitrate(bps: Int)
    fun stop()
}

interface Transport {
    fun start(sessionConfig: SessionConfig): TransportSession
    fun sendVideoConfig(csd: ByteArray, width: Int, height: Int)
    fun sendVideoFrame(data: ByteBuffer, ptsUs: Long, keyFrame: Boolean)
    fun sendAudioFrame(data: ByteBuffer, ptsUs: Long)
    fun close()
}

sealed class SessionState {
    object Idle : SessionState()
    object RequestingConsent : SessionState()
    object Capturing : SessionState()
    object Streaming : SessionState()
    data class Error(val code: Int, val message: String) : SessionState()
}
```

### 6.3 分阶段实现路线

#### M1：有线 DP 扩展（当前，先修稳定性）

**范围**：不做编码/网络，只把现有 F1/F2/F3 做稳。

- **必须修**（引用 `research/lumen-audit.md`）：
  - P0-4：`MirrorService` 在 `createVirtualDisplay()` 前注册 `MediaProjection.Callback`；`onStop()` 释放 VirtualDisplay/Surface。
  - P0-1：Manifest 声明 `WRITE_SECURE_SETTINGS`（或用 Shizuku shell 路径，但需读回校验）。
  - P0-2/P0-3：分辨率/刷新率走 `Display.Mode`/`IDisplayManager`，不要用 `setForcedDisplaySize` 冒充物理分辨率；读回校验。
  - P1-7：`MirrorService` 的宽高/DPI 取外接屏 `Display.Mode`，不要用 Service 的 `resources.displayMetrics`。
  - P1-14：F2 改为 `ActivityOptions.setLaunchDisplayId()` + Shizuku/root 回退，并检查 `canHostTasks`（`dumpsys display`/反射）。
- **增强**：`DisplayManager.DisplayListener` 热插拔；8 秒回滚状态机按 displayId 隔离；`POST_NOTIFICATIONS` 运行时请求。
- **验收**：2560×1440@60 外接屏，扩展/镜像切换 10 次无崩溃；锁屏/解锁后恢复；`dumpsys display` 显示 `canHostTasks=true` 的外接屏；F2 启动应用成功。
- **状态**：**【已实现】** 基础链路；**【需修】** 上述 P0/P1。

#### M2：USB scrcpy 兼容（编码 + USB 传输）

**范围**：整屏采集 + H.264/HEVC 编码 + scrcpy 协议 server + PC 接收。

- **server 端**：
  - 在 Lumen 内新增 `:stream` 模块（Kotlin/Java，无 UI），负责 `MediaProjection`/`VirtualDisplay`/`MediaCodec`/socket。
  - 启动方式二选一：
    1. **Shizuku `newProcess()`** 以 shell 启动 `app_process`（推荐，PC 不需要先 adb push server）；或
    2. PC 端 adb 推 `lumen-server.jar` 并按 scrcpy 方式启动（兼容现有 scrcpy client）。
  - 协议：优先按 scrcpy 4.x 的 video socket 格式实现（codec id + 12 字节 session packet + 12 字节 media packet header）；control socket 可选（先只做视频，键鼠后续）。
- **PC 接收端**：
  - 首选直接复用 scrcpy 客户端（需保证 server 参数/版本兼容）；或
  - 用 FFmpeg（libavcodec）解码 + SDL/Qt 渲染的轻量接收器（可参考 scrcpy `app/src/`）。
- **参数默认**：H.264，1800×2880@60，16–24 Mbps（文本优先）；USB 2.0 不够时降到 1920×1200@60/8–12 Mbps。
- **音频**：M2 先不做音频（或只做 `REMOTE_SUBMIX` 实验开关）；M2.5 再加 Opus/AAC。
- **验收**：USB 2.0 下 1080p60 ≤ 80ms、1440p60 ≤ 100ms；连续 30 分钟无花屏/断流；旋转/分辨率切换可恢复；PC `scrcpy --list-encoders` 能看到设备编码器。
- **状态**：**【需自研】**（协议/编码/服务端），**【可复用】** scrcpy 设计/客户端。

#### M3：无线直连（TCP 优先，WebRTC 可选）

**范围**：同一 Wi-Fi / 手机热点下，PC 无需 USB 即可接收。

- **M3a：TCP 直连**：
  - Lumen 内 `ServerSocket(27183)` + mDNS `_lumen._tcp` 广播 `displayName/port/codec`；PC 接收器输入 6 位配对码或扫码。
  - 复用 M2 的编码/包格式；增加简单鉴权（配对码/HMAC）防止同网段乱连。
  - 自适应码率：接收端每 500ms 回传 `receivedFps/lostPct/rtt`，发送端在 4–30 Mbps 间调整，必要时降分辨率。
  - 支持「手机开热点（`LocalOnlyHotspot`）」作为无路由器场景：`WifiManager.startLocalOnlyHotspot()` 返回 SSID/密码；PC 连入后访问手机地址。需要 `NEARBY_WIFI_DEVICES` / `ACCESS_FINE_LOCATION`（按系统版本）和 Android 17 `ACCESS_LOCAL_NETWORK`。
- **M3b：WebRTC（可选）**：
  - 仅当需要「浏览器接收/公网/NAT 穿透」时启用；实现 `WebRtcTransport`，与 TCP 共用 `EncoderPipeline`（用 WebRTC 的 `VideoEncoder` 接口或直接喂 `MediaCodec` H.264）。
  - 信令：Lumen 自带轻量 WebSocket 信令或复用用户自建服务；STUN 公共服务器 + 可选 TURN。
  - 预期 720p/1080p 自适应，延迟 100–250ms。
- **验收**：Wi-Fi 5GHz 下 1080p60 ≤ 100ms、1440p60 ≤ 120ms；连续 1 小时不崩；断线 3 秒内重连；热点模式可用。
- **状态**：**【需自研】** TCP 服务/发现/配对；**【可复用】** WebRTC SDK。

#### M4：单应用虚拟屏（Shizuku trusted display）

**范围**：在不镜像整屏的情况下，把单个应用启动到虚拟屏并投出去；主屏独立使用。

- **虚拟屏**：照 §2.2，`projection=null` + `TRUSTED/OWN_CONTENT_ONLY/...`；`VirtualDisplayConfig` 宽高/dpi 来自用户设置；`setRequestedRefreshRate` 作为实验项（默认不设，避免黑屏）。
- **应用启动**：`ActivityOptions.setLaunchDisplayId(displayId)` + `FLAG_ACTIVITY_NEW_TASK`；校验 `canHostTasks`；失败回退 Shizuku `IActivityTaskManager`/`am start --display`。
- **输入**：首版只投屏；后续用 `InputRouter` 绑定键鼠/触摸到虚拟屏，或在 PC 接收端做「反向输入注入」（`InputManager.injectInputEvent`）。
- **音频**：`AudioPlaybackCaptureConfiguration.Builder(mediaProjection)` + UID 过滤；或 shell `REMOTE_SUBMIX`（需 Shizuku server）。
- **验收**：主屏可同时刷视频/玩游戏；虚拟屏应用独立运行；切换应用/旋转/分辨率不崩；退出时应用回到主屏（`DESTROY_CONTENT_ON_REMOVAL` 可选，默认销毁或迁移）。
- **状态**：**【需自研】** 生命周期/启动/输入；**【可复用】** jqssun `CreateVirtualDisplay.java` + `PresentManagedVirtualDisplay.java` + `DisplayFlags.java`。

### 6.4 三条路线对比与推荐

| 维度 | 自研 scrcpy 兼容（+ 可选 WebRTC） | 集成 jqssun Mirror 应用 | Miracast（系统） |
|---|---|---|---|
| 延迟 | **最低**（50–100ms LAN） | 低–中（取决于 Mirror/AirPlay/Sunshine，通常 50–150ms） | 中–高（100ms–1s） |
| 画质/参数控制 | **完全可控**（分辨率/码率/帧率/编码/HDR） | 中（Mirror 提供设置，但受其 UI/协议限制） | 低（系统协商） |
| 接收端 | PC 需装 scrcpy/Lumen 接收器 | AirPlay 接收器（Mac/Apple TV/第三方）、Moonlight 客户端、DisplayLink 屏 | 电视/Windows 无线显示，免安装 |
| 开发成本 | 中–高（协议/server/receiver） | **低**（一个 Intent 深链，秒级接入） | 低（MediaRouter，但体验受限） |
| 维护/许可 | 自己维护；scrcpy GPL-3.0 兼容 | 依赖第三方 App 版本/许可证（GPL-3.0） | 系统维护，无代码 |
| 用户体验 | 统一在 Lumen 内，最佳 | **两个 App**，需用户安装 Mirror；跳转后失去 Lumen 控制 | 系统级，入口分散 |
| 推荐 | **M2/M3 主线** | **短期无线/多协议补位**（M1 后即可集成） | **零安装兜底**（可选） |

**推荐组合**：

1. **主线**：M1（DP 稳定）→ M2（USB scrcpy 兼容）→ M3a（TCP 直连）→ M4（单应用虚拟屏）。
2. **短期补位**：M1 完成后，先用 `MirrorIntegrationHelper.openMirrorOverview()` 深链 Mirror，给用户 AirPlay/Moonlight/DisplayLink 能力；不阻塞主线。
3. **可选增强**：M3b WebRTC 用于「浏览器接收/公网」；Miracast 作为电视场景兜底（只做 `MediaRouter` 选路 + `Presentation`，不投入编码）。
4. **不建议**：自己移植 Sunshine 到 Lumen 作为主协议（成本高、与 scrcpy 重叠）；DLNA。

### 6.5 集成 Mirror 的具体方式（如果走捷径）

参考 `android-display-extend` 的 `MirrorIntegrationHelper.java`：

```kotlin
val intent = Intent("io.github.jqssun.displaymirror.action.OPEN_OVERVIEW").apply {
    setPackage("io.github.jqssun.displaymirror")
    addCategory(Intent.CATEGORY_DEFAULT)
    putExtra("source_screen", "extend_overview") // 可选，标识来源
}
if (intent.resolveActivity(packageManager) != null) {
    startActivity(intent)
} else {
    // 回退：应用市场 market://details?id=io.github.jqssun.displaymirror
    // 或 https://github.com/jqssun/android-display-mirror
}
```

注意：这是**跨应用深链**，不是进程内 API；Lumen 无法读取 Mirror 的会话状态/编码参数，也无法保证其未来版本继续支持该 action。建议在关于页标注「需要安装 Mirror」并做版本检测。

---

## 7. 需要采集的本机能力（Lumen Capability Probe 清单）

### 7.1 必采项与判定标准

| 类别 | 采集项 | 判定/用途 | 采集方式 |
|---|---|---|---|
| 系统 | Android 版本/API、Build 指纹、HyperOS 版本 | 确认 API 37/Android 17 行为 | `getprop ro.build.version.sdk`、`getprop ro.build.display.id` |
| 显示 | 内置屏分辨率/刷新率/支持模式 | 1800×2880@120/144 是否真实存在 | `Display.getSupportedModes()`、`dumpsys display` |
| 显示 | 外接屏 `Display.Mode` 列表（2560×1440@60 等） | DP 链路能力 | `DisplayManager.getDisplays()`、`dumpsys display` |
| 显示 | `canHostTasks`、`FLAG_PRESENTATION`、display type | 判断能否承载 Activity | `dumpsys display` 解析 `canHostTasks`（`DisplayInfo` 为 @hide 字段）、反射 `Display.getType()` |
| 显示 | HDR 类型（HDR10/HLG/DV） | 是否做 HDR 档 | `Display.getHdrCapabilities().getSupportedHdrTypes()` |
| 视频编码 | `video/avc`、`video/hevc`、`video/av1` 编码器列表 | 默认编码器/质量档 | `MediaCodecList(REGULAR_CODECS)` + `CodecCapabilities` |
| 视频编码 | 目标尺寸+帧率是否支持（`areSizeAndRateSupported`） | 1800×2880@60/120/144；2560×1440@60/120 | `VideoCapabilities.areSizeAndRateSupported()` |
| 视频编码 | 最大宽/高、对齐、码率范围、profile/level、最大实例数 | UI 可选项/并发限制 | `VideoCapabilities`、`CodecCapabilities` |
| 视频编码 | 硬件/软件/厂商/安全模型 | 选硬件、排除 alias | `MediaCodecInfo.isHardwareAccelerated/isSoftwareOnly/isVendor/getSecurityModel` |
| 视频编码 | 性能点 `PerformancePoint` 是否覆盖目标格式 | 厂商性能保证 | `getSupportedPerformancePoints().covers(format)` |
| 音频 | 输出设备（HDMI/USB/扬声器）、采样率 | DP/USB 音频路由 | `AudioManager.getDevices(GET_DEVICES_OUTPUTS)`、`dumpsys audio` |
| 音频 | `AudioPlaybackCapture` 是否可用、支持 usage | 应用内音频采集 | `AudioPlaybackCaptureConfiguration` 构建 + `AudioRecord` 试建 |
| 音频 | Opus/AAC/FLAC 编码器 | 音频编码选型 | `MediaCodecList` 查 `audio/opus`、`audio/mp4a-latm`、`audio/flac` |
| Wi-Fi | Wi-Fi Direct/P2P 支持、5GHz/6GHz、热点能力 | 无线直连方案 | `pm list features`、`WifiManager.isWifiEnabled`、`WifiP2pManager`、`startLocalOnlyHotspot` 试调用 |
| Wi-Fi | 当前 IP/网段、mDNS 可用性 | 发现/配对 | `ConnectivityManager`、`NetworkInterface`、`NsdManager` |
| USB | USB 主机/配件模式、USB 版本、DP Alt Mode | 有线能力 | `UsbManager.getDeviceList()`、`getPorts()`、`dumpsys usb` |
| USB | USB tethering 设置入口可用性 | RNDIS 备选 | `Settings.ACTION_TETHER_SETTINGS` 解析、`Settings.Global` 读取 |
| 权限 | `INTERNET`、`ACCESS_LOCAL_NETWORK`、`RECORD_AUDIO`、`FOREGROUND_SERVICE_MEDIA_PROJECTION` | 投屏必需权限 | Manifest/运行时检查 |
| 性能 | 编码延迟、丢帧、发热/降频 | 参数上限 | 编码器 PTS + `dumpsys thermalservice` + 30 分钟压力测试 |

### 7.2 一键采集命令（PC adb）

```bash
# 设备信息
adb shell getprop ro.build.version.sdk
adb shell getprop ro.build.version.release
adb shell getprop ro.build.display.id
adb shell getprop ro.product.model

# 显示能力
adb shell dumpsys display > display.txt
adb shell dumpsys SurfaceFlinger > sf.txt
grep -iE "mDisplayId|real|mode|refresh|hdr|canHostTasks|type|FLAG_" display.txt

# 视频/音频编码器
adb shell dumpsys media.codec > media_codec.txt
grep -iE "encoder|video/avc|video/hevc|video/av1|audio/opus|audio/mp4a|width|height|frame|bitrate|profile" media_codec.txt

# 音频路由
adb shell dumpsys audio > audio.txt
grep -iE "HDMI|USB|Speaker|Devices|Active|product strategy" audio.txt

# USB / Wi-Fi
adb shell dumpsys usb > usb.txt
adb shell cmd wifi status
adb shell dumpsys wifi > wifi.txt
grep -iE "p2p|wifi direct|hotspot|5GHz|6GHz|channel" wifi.txt

# 系统特性
adb shell pm list features | grep -iE "wifi|usb|hdr|leanback|touchscreen"
```

### 7.3 运行时探测（Lumen 内实现，输出 JSON）

建议实现 `CapabilityProbe`：

```kotlin
suspend fun collectCapabilities(context: Context): DeviceCapabilities = withContext(Dispatchers.IO) {
    val mimes = listOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_AV1,
    )
    val targetSizes = listOf(
        1800 to 2880, // 平板整屏
        2560 to 1440, // 外接屏
        1920 to 1080, // 兼容档
    )
    DeviceCapabilities(
        sdk = Build.VERSION.SDK_INT,
        model = Build.MODEL,
        encoders = mimes.associateWith { probeEncoders(it) },
        supportMatrix = mimes.flatMap { mime ->
            targetSizes.flatMap { (w, h) ->
                listOf(30.0, 60.0, 90.0, 120.0, 144.0).map { fps ->
                    SupportCell(mime, w, h, fps, isSupported(mime, w, h, fps))
                }
            }
        },
        displays = collectDisplays(context),
        audio = collectAudio(context),
        wifi = collectWifi(context),
        usb = collectUsb(context),
    )
}
```

### 7.4 采集结果记录模板

| 项目 | 命令/API | 本机结果 | 结论 |
|---|---|---|---|
| 面板模式 | `Display.getSupportedModes()` | 1800×2880@60/90/120/144（另有 50/48/30） | 支持 120/144 |
| H.264 硬件编码器 | `MediaCodecList` | `c2.qti.avc.encoder`，XML 上限 4096×2176 | 横向 2880×1800 可用；竖向 1800×2880 需旋转/缩放 |
| HEVC 硬件编码器 | 同上 | `c2.qti.hevc.encoder`，XML 上限 4096×2176 | 同上；4K 实测 17–38fps |
| AV1 编码器 | 同上 | `c2.android.av1.encoder`（软件，720p 20–35fps） | 不启用默认 AV1 |
| 最大实例数 | `CodecCapabilities.getMaxSupportedInstances()` | 未采集（待运行时探测） | 并发编码/预览上限 |
| 外接 DP 模式 | `dumpsys display` | 2560×1440@60 native；4K 最高 30 | M1 验收基准 |
| HDR | `Display.getHdrCapabilities()` | 内置屏 [1,2,3,4]；外接屏待接显示器复测 | 是否做 HDR 开关 |
| 音频采集 | `AudioPlaybackCapture` 试建 | 未实测 | 能否应用内采集 |
| Wi-Fi P2P/热点 | `WifiP2pManager` / `startLocalOnlyHotspot` | 特性有 WFD_R2/P2P/AP_STA；入口未暴露 | M3 直连方案 |
| USB tethering | `Settings.ACTION_TETHER_SETTINGS` + `dumpsys usb` | 未实测 | M2 备选 |
| 编码延迟 | `MediaCodec` PTS 差值 | 未实测（目标 <20ms） | 参数调优 |

> **本机编码尺寸提醒**：`c2.qti.avc.encoder` / `c2.qti.hevc.encoder` 的 XML 最大高度是 **2176**，所以 `1800×2880`（竖屏）不能直接作为编码尺寸；应使用横向逻辑尺寸 **2880×1800**（宽 2880 ≤ 4096、高 1800 ≤ 2176），或先缩放到支持尺寸。Lumen 的 `ro.media.recorder-max-base-layer-fps=60` 也意味着采集通常 60fps 上限。

---

## 8. 风险与开放问题

1. **HyperOS 对隐藏 API/虚拟屏的限制**：jqssun 的实现证明可行，但不同 HyperOS 版本/机型可能拦截 `IDisplayManager.createVirtualDisplay`、`setLaunchDisplayId` 或 `TRUSTED` flags；必须真机验证并准备回退（MediaProjection 应用共享）。
2. **MediaProjection 单次 token**：Android 14+ 一个 token 只能 createVirtualDisplay 一次；编码器重建/旋转时不要重复调用，改用 `resize`/`setSurface` 或重新申请授权。
3. **Android 17 `ACCESS_LOCAL_NETWORK`**：Lumen targetSdk 37，所有局域网 socket/发现都必须申请该运行时权限；否则 Wi-Fi 直连/WebRTC 本地候选会被系统拒绝。官方：<https://developer.android.google.cn/privacy-and-security/local-network-permission>
4. **音频策略**：`AudioPlaybackCapture` 对 targetSdk<29 的应用默认不可捕获；DRM/语音通话/系统音可能无法采集；`REMOTE_SUBMIX` 需要 shell/系统权限。产品要明确「音频可能缺失」并给 UI 提示。
5. **编码器差异**：同一 SoC 不同厂商的 profile/level/bitrate 支持不同；`MediaCodecList` 可能返回软件编码器冒充；必须用 `areSizeAndRateSupported` + 冒烟测试。
6. **热/功耗**：1800×2880@120 编码会显著发热；长时间投屏建议 60fps + 动态降码率，并监听 `PowerManager`/thermal 状态。
7. **GPL 合规**：scrcpy 是 GPL-3.0-or-later，Lumen 也是 GPL-3.0-or-later，直接复用代码/二进制需保留版权声明、提供源码；集成 Mirror 也需遵守 GPL-3.0。
8. **PC 接收器维护**：如果自研接收器，Windows/macOS/Linux 三平台解码/渲染/驱动适配是长期成本；优先复用 scrcpy 客户端/FFmpeg+SDL。
9. **Miracast 兼容性**：Windows 的「无线显示器」可选功能、电视的 Miracast 实现差异大；不要把它作为唯一无线方案。
10. **待实测**：本报告基于官方文档/AOSP 源码/本地参考实现；小米平板 6 Pro 的实际编码器能力、HDR、Wi-Fi P2P/热点、HyperOS 虚拟屏行为需按 §7 清单采集确认。

---

## 9. 参考资料

### 官方文档（Android Developers，国内镜像 `developer.android.google.cn`）

- MediaProjection 指南（Android 14 应用屏幕共享、Android 15 QPR1 状态栏提示、锁屏停止）：<https://developer.android.google.cn/media/grow/media-projection>
- `MediaProjection` / `MediaProjectionManager`：<https://developer.android.google.cn/reference/android/media/projection/MediaProjection>、<https://developer.android.google.cn/reference/android/media/projection/MediaProjectionManager>
- `MediaProjectionConfig` / `Builder`（Android 17 候选源/音频开关）：<https://developer.android.google.cn/reference/android/media/projection/MediaProjectionConfig>、<https://developer.android.google.cn/reference/android/media/projection/MediaProjectionConfig.Builder>
- `VirtualDisplay`（resize/setSurface/setRotation）：<https://developer.android.google.cn/reference/android/hardware/display/VirtualDisplay>
- `DisplayManager`（VIRTUAL_DISPLAY_FLAG_*、DISPLAY_CATEGORY_PRESENTATION）：<https://developer.android.google.cn/reference/android/hardware/display/DisplayManager>
- `Display`（FLAG_PRESENTATION 等）：<https://developer.android.google.cn/reference/android/view/Display>
- `MediaCodec`（Surface 输入、async、动态码率、请求 IDR）：<https://developer.android.google.cn/reference/android/media/MediaCodec>
- `MediaCodecList`：<https://developer.android.google.cn/reference/android/media/MediaCodecList>
- `MediaCodecInfo`（硬件/软件/厂商/安全模型）：<https://developer.android.google.cn/reference/android/media/MediaCodecInfo>
- `MediaCodecInfo.CodecCapabilities`（profile/level、color formats、max instances）：<https://developer.android.google.cn/reference/android/media/MediaCodecInfo.CodecCapabilities>
- `MediaCodecInfo.VideoCapabilities`（宽高/帧率/码率范围、对齐、performance points）：<https://developer.android.google.cn/reference/android/media/MediaCodecInfo.VideoCapabilities>
- `MediaFormat`（KEY_BIT_RATE/KEY_MAX_FPS_TO_ENCODER/KEY_LATENCY/KEY_COLOR_*）：<https://developer.android.google.cn/reference/android/media/MediaFormat>
- `ActivityOptions#setLaunchDisplayId`：<https://developer.android.google.cn/reference/android/app/ActivityOptions>
- `Presentation`：<https://developer.android.google.cn/reference/android/app/Presentation>
- `MediaRouter` / `RouteInfo`（ROUTE_TYPE_LIVE_VIDEO / selectRoute / getPresentationDisplay）：<https://developer.android.google.cn/reference/android/media/MediaRouter>、<https://developer.android.google.cn/reference/android/media/MediaRouter.RouteInfo>
- 音频播放采集：<https://developer.android.google.cn/media/platform/av-capture>、`AudioPlaybackCaptureConfiguration`：<https://developer.android.google.cn/reference/android/media/AudioPlaybackCaptureConfiguration>
- Wi-Fi Direct：<https://developer.android.google.cn/develop/connectivity/wifi/wifi-direct>
- USB Host：<https://developer.android.google.cn/develop/connectivity/usb/host>
- ADB（forward/reverse、无线调试）：<https://developer.android.google.cn/tools/adb>
- dumpsys：<https://developer.android.google.cn/tools/dumpsys>
- Android 17 行为变更（所有应用）：<https://developer.android.google.cn/about/versions/17/behavior-changes-all>
- Android 17 targetSdk 行为变更（ACCESS_LOCAL_NETWORK）：<https://developer.android.google.cn/about/versions/17/behavior-changes-17>
- 本地网络权限：<https://developer.android.google.cn/privacy-and-security/local-network-permission>
- Android 17 版本概览：<https://developer.android.google.cn/about/versions/17>

### AOSP 源码（关键验证）

- `VirtualDisplayAdapter.shouldOnlyMirror()` 与 `LogicalDisplay.validateCanHostTasksLocked()`（Android 17）：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/display/VirtualDisplayAdapter.java>（GitHub 镜像：<https://github.com/GrapheneOS/platform_frameworks_base/blob/17/services/core/java/com/android/server/display/VirtualDisplayAdapter.java>）
- `DisplayInfo.canHostTasks`：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/DisplayInfo.java>
- `DisplayManager` 隐藏 flags（TRUSTED/OWN_DISPLAY_GROUP/DEVICE_DISPLAY_GROUP）：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/hardware/display/DisplayManager.java>
- `RemoteDisplay`（@hide，系统内部 Wi-Fi display）：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/RemoteDisplay.java>

### 开源项目

- scrcpy：<https://github.com/Genymobile/scrcpy>（`doc/develop.md`、`doc/virtual-display.md`、`doc/audio.md`、`doc/video.md`、`doc/connection.md`）
- scrcpy 作者仓库：<https://github.com/rom1v/scrcpy>
- CheckVideoCodecs：<https://github.com/rom1v/CheckVideoCodecs>
- rtstreamer：<https://github.com/rom1v/rtstreamer>
- sndcpy：<https://github.com/rom1v/sndcpy>
- Moonlight Android：<https://github.com/moonlight-stream/moonlight-android>
- moonlight-common-c：<https://github.com/moonlight-stream/moonlight-common-c>
- Sunshine：<https://github.com/LizardByte/Sunshine>
- jqssun/android-display-extend：<https://github.com/jqssun/android-display-extend>
- jqssun/android-display-mirror：<https://github.com/jqssun/android-display-mirror>
- WebRTC：<https://webrtc.org/>、<https://webrtc.googlesource.com/src/>
- webrtc-sdk（Android 预编译）：<https://github.com/webrtc-sdk/webrtc>
- Shizuku：<https://github.com/RikkaApps/Shizuku>、<https://github.com/RikkaApps/Shizuku-API>
- DisplayPort over USB-C（VESA）：<https://www.displayport.org/displayport-over-usb-c/>

### 本地代码参考

- `lumen-project`：`app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt`（当前 MediaProjection + Presentation 镜像）、`core/src/main/java/dev/lumen/core/display/*`（显示枚举/参数）。
- `android-display-extend-main`：`app/src/main/java/io/github/jqssun/displayextend/job/CreateVirtualDisplay.java`、`DisplayFlags.java`、`PresentManagedVirtualDisplay.java`、`MirrorIntegrationHelper.java`。
- `android-display-mirror-main`：`app/src/main/java/io/github/jqssun/displaymirror/ProjectionService.java`、`job/CreateVirtualDisplay.java`、`sunshine/SunshineServer.java`、`sunshine/ProjectViaSunshine.java`、`airplay/AirPlayService.java`、`AndroidManifest.xml`。
- `research/lumen-audit.md`：Lumen 现有实现的 P0/P1 问题清单（尤其 P0-4 MediaProjection Callback）。
