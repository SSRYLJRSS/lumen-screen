# Lumen 修复与演进实施清单（给 PC 端开发用）

> 对应审计：`lumen-audit.md`（37 条，P0×4/P1×17/P2×16）。本文件只给“先改什么、怎么改、改完怎么验”，按优先级排序。
> 结论：**F1 现有 DP 链路先修 4 个 P0；“虚拟屏 + 自定义分辨率/刷新率 + 单应用/整屏 + 有线/无线”作为 M4 新功能单独实现，不要继续在现有 `MirrorService` 上堆逻辑。**

## 0. 建议的模块边界

```text
app/
  ui/                  Compose 界面（现有 HomeScreen 拆分）
  service/
    MirrorService.kt          F1 整屏镜像（MediaProjection → Presentation）
    VirtualDisplayService.kt  M4 虚拟屏（Shizuku IDisplayManager）
    CastService.kt            M5 无线串流（MediaCodec + 网络）
  display/
    DisplayCapabilities.kt    模式/密度/HDR/编码能力探测
core/
  display/
    VirtualDisplayController.java   创建/释放虚拟屏
    DisplayModeController.java      模式读写 + 主动校验
    AppLauncher.java                ActivityOptions / IActivityTaskManager 启动
  input/InputRouter.java            输入关联 + 恢复
  shizuku/Permissions.java          真实权限校验
```

## 1. P0 立即修（现有功能可用性）

### P0-1 Manifest 增加 `WRITE_SECURE_SETTINGS`，并把授权判定改为真实检查

`app/src/main/AndroidManifest.xml` 当前只有 5 个权限（第 4-8 行），没有 `WRITE_SECURE_SETTINGS`；`core/.../Permissions.java:19-20` 却 `pm grant` 它。`pm grant` 对未声明权限不会真正授予，但命令退出 0，导致 `grant:root:OK` 假成功。

```xml
<!-- app/src/main/AndroidManifest.xml -->
<uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS"
    tools:ignore="ProtectedPermissions" />
<!-- 如只走 Shizuku，也可不加；但不要再用 pm grant 假授权 -->
```

```java
// core/.../Permissions.java
public static boolean hasWriteSecureSettings(Context ctx) {
    return ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
            == PackageManager.PERMISSION_GRANTED;
}
// 不要缓存 granted；每次操作前检查，或只在 checkSelfPermission 为 true 时置缓存
```

> 参考：`android-display-extend/app/src/main/AndroidManifest.xml:5-7` 声明了该权限；`PermissionManager.java` 用 `IPermissionManager.grantRuntimePermission` 通过 Shizuku 真授权。

### P0-2 分辨率/刷新率：区分「用户偏好」「当前 active」「物理模式」

`DisplayConfig.setModePref()`（`DisplayConfig.java:83-90`）只调用 `ShizukuBridge.setPreferredMode()`，而 `ShizukuBridge.setPreferredMode()`（`ShizukuBridge.java:177-200`）调用 `IDisplayManager.setUserPreferredDisplayMode`。本机实测：**偏好写入成功，但 `get-active-mode` 仍是 60Hz**（见 `runtime-evidence.md` §2.1）。因此 UI 不能把“偏好已写入”当成“模式已切换”。

修复建议：

1. `setModePref` 先 `setUserPreferredDisplayMode(displayId, mode, storeMode=true)`；传入的 W/H/R 必须**从 `getSupportedModes()` 原样取**（`findMode` 要求精确匹配，float 不能自己重组）；
2. 用 `IDisplayManager.getUserPreferredDisplayMode(displayId)` / `cmd display get-user-preferred-display-mode` 读回确认“偏好”；
3. 用 `dumpsys display` 或 `cmd display get-active-mode` 读回 **active mode**；只有 active mode 改变才显示成功；
4. 若 HyperOS 只改偏好不改 active，UI 明确提示“系统动态刷新策略覆盖，当前仍为 60Hz；外接屏/重启后才可能生效”；
5. 对外接屏，增加 `setForcedDisplaySize` 作为“逻辑分辨率”路径；物理 HDMI 时序由显示器/DP 链路决定，不要承诺软件强制 4K60。

`DisplayRepository.list()`（`DisplayRepository.java:70-78`）把 `d.getMode()` 当成 current；本机实测 `d.getMode()` 返回 120Hz、系统 active 是 60Hz。建议改用：

```java
// 伪代码：优先读系统 active mode，失败再退回 public API
int activeModeId = DisplayProbe.getActiveModeId(displayId); // cmd display get-active-mode / dumpsys
float activeRefresh = DisplayProbe.getRefresh(activeModeId);
```

### P0-3 自定义分辨率：先明确「逻辑分辨率」还是「HDMI 物理模式」

`DisplayConfig.setSize()` 走 `IWindowManager.setForcedDisplaySize`，这只改变 Android 逻辑显示尺寸，不会改变 HDMI 输出的物理时序。产品上应拆成两个概念：

- **逻辑分辨率**（SurfaceFlinger/WMS）：`setForcedDisplaySize`，可任意宽高，窗口按此渲染；
- **物理输出模式**（HDMI/DP）：`Display.Mode` / `setUserPreferredDisplayMode`，只能在显示器 EDID 支持的模式中选择。

UI 文案应写“逻辑分辨率（会由显示器缩放）”与“输出模式（显示器支持列表）”；不要把“自定义 3840×2160”当成 HDMI 4K 模式。

### P0-4 MirrorService：先注册 MediaProjection.Callback，且使用正确的显示 metrics

`MirrorService.kt:38-58` 在 `getMediaProjection` 后直接进入 `Presentation` → `createVirtualDisplay`，没有 `registerCallback`。Android 14+/targetSdk 37 要求注册 callback；参考 `android-display-mirror/ProjectionService.java:70-85`。

```kotlin
// MirrorService.onStartCommand，紧跟 projection = mp
mp.registerCallback(object : MediaProjection.Callback() {
    override fun onStop() {
        virtualDisplay?.release(); virtualDisplay = null
        stopSelf()
    }
}, Handler(Looper.getMainLooper()))
```

同时建议：

- `Presentation` 内不要依赖 `resources.displayMetrics` 的隐式值；显式用 `display.getRealMetrics(DisplayMetrics())`，或从 `DisplayRepository` 传入目标宽高/DPI。
- Android 14+ 整屏采集使用 `MediaProjectionConfig.createConfigForDefaultDisplay()`（参考 Mirror `MainActivity.java:345-356`），否则用户可选“单个应用”，镜像结果可能不是整屏。
- 一个 MediaProjection token 只创建一次 VirtualDisplay；`surfaceDestroyed` 时 `release()` 并重建，不要复用已 release 的对象。

## 2. P1 安全网与输入（下一批）

| 问题 | 位置 | 最小修复 |
|---|---|---|
| 8 秒回滚重复点击重置不了计时 | `HomeScreen.kt:197-210` | `pending` 改为 token（含自增 id + action）；每次点击 `pending = ActionToken(id, ...)`，`LaunchedEffect(token)` 以 token 为 key；只对成功结果启动计时 |
| 命令失败也启动回滚 | `HomeScreen.kt:505-518` | `onRunCmd` 返回结果；仅当 `result` 含 `OK` 或 `shizuku:OK` 时 `onPending` |
| 成功/保留后不刷新 | `HomeScreen.kt:250` / 详情 | `onKeep` / 命令成功后 `refresh()`；显示 active/偏好两个值 |
| 悬浮球可能选到虚拟屏 | `FloatingBallService.kt:71-81` | 用 `DisplayRepository`，过滤 `type==TYPE_EXTERNAL` 或 `FLAG_PRESENTATION && type!=TYPE_VIRTUAL`；不要 fallback 到任意非 0 |
| 长按恢复后 ACTION_UP 又 toggle | `FloatingBallService.kt` 触摸回调 | 长按触发后设 `suppressClick=true`；ACTION_UP 检查后清空 |
| 主线程跑 `su dumpsys input` 易 ANR | `FloatingBallService.toggle` | 全部放 `Thread`/`Dispatchers.IO`，UI 只更新结果 |
| `isOnExternal` 只支持 root | `InputRouter.java:113-140` | 改用 Shizuku `IInputManager`/`dumpsys input` 读取；Shizuku-only 设备也要能判断 |
| `restoreAll` 在 internalUid 为空时仍移除关联 | `InputRouter.java:63-88` | 先拿到 internal uniqueId；为空则拒绝 remove，避免搁浅 |
| `LaunchOnDisplay` 只 root `am start` | `LaunchOnDisplay.java` | 优先 `ActivityOptions.setLaunchDisplayId` 从 app 进程启动；失败用 Shizuku `IActivityTaskManager.startActivity` |
| `AudioRoute` 需 MODIFY_AUDIO_ROUTING | `AudioRoute.java` | 不要宣称可切 HDMI 音频；先做能力探测，失败明确提示“系统策略限制” |

## 3. M4 虚拟屏：直接复用 android-display-extend / android-display-mirror 的实现

### 3.1 创建（projection=null，能承载 App）

```java
// 参考 android-display-extend/job/CreateVirtualDisplay.java:71-108 / android-display-mirror 同文件
VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(name, width, height, dpi)
        .setSurface(surface)
        .setFlags(flags); // PUBLIC|OWN_CONTENT_ONLY|SUPPORTS_TOUCH|TRUSTED|SHOULD_SHOW_SYSTEM_DECORATIONS|OWN_DISPLAY_GROUP|ALWAYS_UNLOCKED|TOUCH_FEEDBACK_DISABLED|DEVICE_DISPLAY_GROUP
// 自定义刷新率：先不设，跟随物理屏；确认 SurfaceFlinger 合成正常后再实验性 setRequestedRefreshRate()
// Mirror 源码注释：某些面板设了 requested refresh rate 会因合成相位对不上导致黑屏
VirtualDisplayConfig config = builder.build();
IDisplayManager dm = IDisplayManager.Stub.asInterface(
        new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display")));
int displayId = dm.createVirtualDisplay(config, callback, /*projection=*/ null, "com.android.shell");
// packageName 必须与调用 uid 匹配；Shizuku 用 shell uid 2000 最稳；root 需注意 ownerUid=0/SELinux 可能导致 trusted display 不可靠
```

关键：

- **projection=null** 才可承载 Activity；绑定 MediaProjection 的虚拟屏在 Android 17 上 `canHostTasks=false`，只能 mirror。
- `VirtualDisplayConfig.Builder.setRequestedRefreshRate(float)`（API 34+）可用于自定义刷新率，但**有黑屏风险**：android-display-mirror 的 `CreateVirtualDisplay.java:193` 明确注释“不设 refresh rate，某些面板合成相位对不上会黑屏”。Lumen 应默认不设，先按物理屏刷新率；把自定义刷新率做成实验开关并逐档验证。
- 虚拟屏承载 App：`ActivityOptions.makeBasic().setLaunchDisplayId(displayId)`，从 app 进程 `startActivity`；若受限制，Shizuku `IActivityTaskManager.startActivityAsUserWithFeature`。

### 3.2 把虚拟屏内容显示到外接屏

参考 `android-display-extend/ManagedVirtualDisplayActivity.java`：在 **外接显示器上** 启动一个 Activity，Activity 内的 `SurfaceView` 的 `Surface` 就是虚拟屏的输出；触摸事件按 `display.getRotation()` 坐标变换后 `IInputManager.injectInputEvent(event, 0)` 注入虚拟屏。Lumen 可实现为 `VirtualDisplayPresentationActivity`。

### 3.3 整屏镜像 / 单应用

- 整屏镜像：`MediaProjectionConfig.createConfigForDefaultDisplay()` + `MediaProjection.createVirtualDisplay(..., AUTO_MIRROR, surface, ...)`。
- 单应用：`ActivityOptions.setLaunchDisplayId(virtualDisplayId)` 把目标 App 启动到虚拟屏；主屏独立。
- 不要用 `MediaProjection` 的“单应用共享”来实现“独立应用实例”——它只是把原应用窗口内容捕获过来，主屏仍占用。

## 4. M5 无线：推荐顺序

1. **集成 Mirror（最快）**：`android-display-mirror` 已实现 AirPlay 2/1 + Moonlight/Sunshine + DisplayLink；通过 action `io.github.jqssun.displaymirror.action.OPEN_OVERVIEW` 拉起（Extend 的 `MirrorIntegrationHelper.java` 就是模板）。Lumen 只需增加 `INTERNET`/本地网络权限（若自己加网络功能）。
2. **自研 scrcpy 兼容**：`MediaProjection → MediaCodec.createInputSurface() → H.264 Annex-B → TCP`，PC 端用 scrcpy/ffmpeg 解码；延迟最低，适合 PC 开发场景。
3. **WebRTC**：浏览器零安装，适合跨网络；需要信令服务，延迟/功耗高于 scrcpy。
4. **Miracast**：系统级、电视免安装，但 HyperOS MediaRouter 未暴露 Wi-Fi Display provider；自研成本高，不建议作为 Lumen 的第一版。

## 5. 验收矩阵（必须逐项在 Xiaomi Pad 6 Pro / HyperOS 4.0 上跑）

| 场景 | 操作 | 通过标准 |
|---|---|---|
| F1 整屏镜像 | 外接 Mi Monitor，Lumen F1 镜像 | 无 SecurityException/IllegalStateException；外接屏显示整屏；旋转/分辨率变化后仍正常 |
| F1 分辨率 | 选择 2560×1440@60 / 1920×1080@120 | `dumpsys display` 中 active mode 与选择一致；Lumen UI 显示 active 值 |
| F1 DPI | 外接屏 DPI 160→240→恢复 | `wm density -d 2` 与 `dumpsys display` 一致；无残留 |
| F2 单应用 | 选择 App 投到外接屏 | App 独立实例；主屏可操作；`canHostTasks=true` |
| F3 输入 | 蓝牙键盘 + 鼠标，切换外部/平板 | `dumpsys input` 的 `AssociatedDisplayUniqueIdByDescriptor` 正确；长按恢复不二次 toggle |
| M4 虚拟屏 | 创建 1920×1080@60/120、2560×1440@60 | `dumpsys display` 出现新 VIRTUAL display，`canHostTasks=true`；App 能启动；可删除 |
| M4 触摸 | 在外接屏上操作虚拟屏 App | 坐标正确（旋转 0/90/180/270 各测） |
| M5 无线 | PC 端接收（scrcpy/Mirror） | 延迟（目标 <100ms 局域网）、画质/码率可调；断线重连 |

## 6. 构建与验证环境

- PC 端源码已从 `http://10.6.22.1:8765/` 拉取；本工作区已补齐 `app/build.gradle`、`core/build.gradle`、`hidden-api-stub/build.gradle`、`gradlew`、`gradle/wrapper/*`（之前审计 P2-11 的“快照缺构建文件”已不适用）。
- `local.properties` 指向 Windows SDK；Linux CI 用 `ANDROID_HOME`/`sdk.dir` 覆盖。
- 构建：`:app:assembleDebug`；单测：`:core:testDebugUnitTest`。
- 真机安装：`adb install -r app-debug.apk`；调试时保持 `adb logcat -s Lumen:* AndroidRuntime:*`。
