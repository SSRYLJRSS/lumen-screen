# Lumen 源码审计报告

> 审计对象：`/root/workspace/lumen-project`（app / core / hidden-api-stub 三模块，约 2900 行源码与文档）
> 参考实现：`/root/workspace/android-display-extend-main`（jqssun/android-display-extend，GPL-3.0）
> 审计方式：静态源码审计 + CHANGELOG 交叉核对 + Android 14/15/17（SDK 37）平台契约核对。**未修改任何源码。**
> 说明：本次同步到 `/root/workspace/lumen-project` 的快照缺少三个模块的 `build.gradle`、`gradlew` 脚本，无法在该快照直接编译；运行时结论基于源码与平台 API 契约，构建项单独列在 P2。
> **2026-11-23 补记**：已从 PC 端源码服务器 `http://10.6.22.1:8765/` 补回 `app/build.gradle`、`core/build.gradle`、`hidden-api-stub/build.gradle`、`gradlew`、`gradle/wrapper/*`、`gradle.properties`、`settings.gradle`、根 `build.gradle` 与 `local.properties`；P2-11 的“快照缺构建文件”已不再适用（`local.properties` 仍是 Windows `sdk.dir`，Linux 构建需改路径）。

## 一、严重级别统计

| 级别 | 数量 | 判定标准 |
|---|---:|---|
| P0 | 4 | 直接导致核心功能不可用、每次必现崩溃/报错，或直接对应主诉症状的根因 |
| P1 | 17 | 核心功能在常见设备/系统配置下失效、结果错误，或破坏 8 秒安全回滚、输入路由安全网 |
| P2 | 16 | 边缘场景、兼容性/健壮性、诊断与体验问题，不单独解释主症状 |
| **合计** | **37** | |

## 二、与用户症状的对应关系

### 症状 A：「分辨率改不了」

| 直接相关条目 | 关系说明 |
|---|---|
| P0-1 | Manifest 未声明 `WRITE_SECURE_SETTINGS`，应用进程内 `IWindowManager` 写入（分辨率/DPI/旋转）必然被 SecurityException 拒绝；只剩 Shizuku shell fallback，而 CHANGELOG v0.18 已证明该 fallback 在 HyperOS 不生效，这是“所有显示参数都不生效”的第一根因 |
| P0-2 | 分辨率/刷新率“模式切换”仍走 Shizuku shell 的 `setUserPreferredDisplayMode`，CHANGELOG v0.18 已明确说该路径在 HyperOS 不生效，v0.19 没有迁移 |
| P0-3 | “自定义分辨率”实际调用 `setForcedDisplaySize`，只改变逻辑尺寸，完全不改变 HDMI 物理输出模式；用户看到显示器仍是原分辨率 |
| P1-2 | UI 的“当前分辨率”取 `Display.Mode` 的物理宽高，不取 forced 后的逻辑宽高，所以即使底层改成功，界面仍显示旧值 |
| P1-3 / P1-4 / P1-5 / P1-6 | 8 秒回滚状态机不重置、失败也计时、成功后不刷新、Activity 重建即丢失，进一步造成“操作没反应/被自动改回去”的观感 |

### 症状 B：「虽然能投屏但每次报错」

| 直接相关条目 | 关系说明 |
|---|---|
| P0-4 | `MirrorService` 未在 `MediaProjection.createVirtualDisplay()` 前注册 `MediaProjection.Callback`；targetSdk 37 / Android 14+ 会抛 `IllegalStateException`，每次 `surfaceCreated` 必现 |
| P1-1 | `Permissions` 会把部分失败输出当成授权成功，日志里出现自相矛盾的 `grant:...` 成功串，随后实际调用又抛 SecurityException，用户看到“每次都报错”的 Toast |
| P1-16 | `WindowManagerBridge` / `ShizukuBridge` 只根据“反射调用没有抛异常”返回 `OK`，HyperOS 静默忽略时也显示成功/失败混杂串 |
| P1-8 | `createScreenCaptureIntent()` 在 Android 14+ 默认允许用户选择单应用，产品文案却是“镜像这块屏/整屏复制”；AUTO_MIRROR 本身是 MediaProjection 的标准 flag，但无法弥补捕获范围不确定，单应用选择时外接屏只显示该应用 |
| P2-1 | Android 13+ 未请求 `POST_NOTIFICATIONS`，前台服务通知不可见，用户只能看到异常提示而看不到正常的镜像状态 |

### 症状 C：「很多功能不适配澎湃 4（Android 17 / SDK 37）」

| 直接相关条目 | 关系说明 |
|---|---|
| P0-4 | MediaProjection Callback 是 Android 14+ 的强制契约，SDK 37 上必现 |
| P1-8 | Android 14+ 的 `MediaProjectionConfig` / 单应用屏幕共享、Android 17 投影虚拟屏仅镜像不能承载任务 |
| P1-14 | F2 仍依赖 root `am start --display`，没有 `ActivityOptions.setLaunchDisplayId` + Shizuku 回退，Android 17 多显示屏策略下极易失败 |
| P1-15 | AudioRoute 依赖 `@SystemApi` 且缺 `MODIFY_AUDIO_ROUTING`，新系统上权限检查更严格 |
| P1-17 | `HiddenApiBypass` 在 `onCreate` 才注入且版本 6.1 对 SDK 37 支持存疑；hidden API 被拦截后大量反射功能退化 |
| P2-12 | Shizuku 13.x 的 `newProcess` 反射、`IInputManager.Stub`/`SystemServiceHelper` 绑定存在版本兼容风险 |
| P2-11 | 当前快照缺模块构建脚本，compile/targetSdk 37 的构建链无法复现验证 |

## 三、AndroidManifest 权限与调用链核对

| 权限 | 声明情况（`lumen-project/app/src/main/AndroidManifest.xml`） | 实际调用链 | 结论 |
|---|---|---|---|
| `android.permission.WRITE_SECURE_SETTINGS` | **未声明**（第 4–8 行只有 SYSTEM_ALERT_WINDOW、Shizuku API、FOREGROUND_SERVICE、FOREGROUND_SERVICE_MEDIA_PROJECTION、POST_NOTIFICATIONS） | `DisplayConfig.setSize/setDensity/setRotation` → `Permissions.ensureWriteSecureSettings()` → `WindowManagerBridge` 应用进程 `IWindowManager`；另 `Permissions.java:20` 用 `pm grant` 授权 | **P0-1，必修**。未在 manifest 声明时，`pm grant` 不能把该权限授予应用，`IWindowManager` 写入会 SecurityException |
| `android.permission.INTERNET` | **未声明** | 全源码检索无 `HttpURLConnection`/`Socket`/`URL`/WebView/网络调用；Shizuku 通过 Binder + `ShizukuProvider`（ContentProvider）通信 | **不是当前 bug**。Shizuku 客户端不需要 INTERNET；若后续加远程诊断/更新/反馈才需要补。不要为了“看起来完整”盲加网络权限 |
| `android.permission.SYSTEM_ALERT_WINDOW` | 第 4 行已声明 | `HomeScreen.toggleBall` → `Settings.canDrawOverlays` → `FloatingBallService.addView(TYPE_APPLICATION_OVERLAY)` | 正常 |
| `android.permission.FOREGROUND_SERVICE` | 第 6 行已声明 | `MirrorService.startForeground()` | 正常 |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION` | 第 7 行已声明 | `MirrorService` 的 `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` | 正常（P0-4 是 Callback 问题，不是权限问题） |
| `android.permission.POST_NOTIFICATIONS` | 第 8 行已声明 | 但全源码没有 `requestPermissions`/`RequestPermission` 调用 | **P2-1**：Android 13+ 前台服务通知不可见 |
| `moe.shizuku.manager.permission.API_V23` | 第 5 行已声明 | `ShizukuBridge` / `ShizukuProvider` | 正常 |
| `android.permission.INTERACT_ACROSS_USERS_FULL` | 仅作为 `ShizukuProvider` 的 `android:permission` 属性（第 47 行），不是 `uses-permission` | `ShizukuProvider` 导出保护 | 正常（不需要应用自己持有） |
| `android.permission.QUERY_ALL_PACKAGES` | 未声明 | `AppRepository.installed()` 的 `queryIntentActivities(MAIN/LAUNCHER)` | 不需要：`<queries>`（第 10–15 行）已声明 launcher 查询 |
| `android.permission.WRITE_SETTINGS` | 未声明 | 代码只用 `WRITE_SECURE_SETTINGS`，不写 `Settings.System` | 不需要 |

> 关键结论：**真正缺的是 `WRITE_SECURE_SETTINGS`，不是 INTERNET。** 参考实现 `android-display-extend-main/app/src/main/AndroidManifest.xml:5-7` 明确声明了 `WRITE_SECURE_SETTINGS`（并带 `tools:ignore="ProtectedPermissions"`），这是 Lumen 与参考实现最直接的权限差距。

## 四、P0 问题

### P0-1 未声明 `WRITE_SECURE_SETTINGS`，应用进程内所有显示参数写入必然被拒

- **位置**：`lumen-project/app/src/main/AndroidManifest.xml:4-8`；`lumen-project/core/src/main/java/dev/lumen/core/shizuku/Permissions.java:19-20`；`lumen-project/core/src/main/java/dev/lumen/core/display/WindowManagerBridge.java:50-80`。
- **触发条件**：任何一次分辨率、DPI、旋转操作（`DisplayConfig.setSize/setDensity/setRotation`，以及对应的 `reset*`）；尤其是澎湃 4 首次使用、未 root 仅 Shizuku 的设备。
- **根因**：App 的 manifest 没有声明 `android.permission.WRITE_SECURE_SETTINGS`。`Permissions.ensureWriteSecureSettings()` 试图用 `pm grant dev.lumen.screen android.permission.WRITE_SECURE_SETTINGS` 给自身授权，但 `pm grant` 只能授予应用在 manifest 中请求过的权限（且 `WRITE_SECURE_SETTINGS` 属于 `signature|privileged|development` 的可开发授权类型）；未声明时 `pm grant` 直接失败。随后 `WindowManagerBridge` 以应用 UID 调用 `IWindowManager.setForcedDisplaySize/setForcedDisplayDensityForUser` 时没有该权限，抛 `SecurityException`；`DisplayConfig` 只能退到 `ShizukuBridge`（shell UID），而 CHANGELOG v0.18 已明确说 HyperOS 上 shell 的 `wm -d` 路径不生效。
- **证据**：

```xml
<!-- app/src/main/AndroidManifest.xml:4-8：没有任何 WRITE_SECURE_SETTINGS -->
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

```java
// Permissions.java:19-20
private static final String CMD =
        "pm grant dev.lumen.screen android.permission.WRITE_SECURE_SETTINGS";
```

```java
// WindowManagerBridge.java:50-56
public static String setForcedSize(int displayId, int w, int h) {
    try {
        return call(iwm(), "setForcedDisplaySize", 3, displayId, w, h);
    } ...
}
```

- **修复建议**：
  1. 在 `app/src/main/AndroidManifest.xml` 增加（并补 `xmlns:tools`）：
     `<uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" tools:ignore="ProtectedPermissions" />`。
  2. `Permissions` 不要硬编码包名，改用 `context.getPackageName()` / `BuildConfig.APPLICATION_ID`；授权后用 `context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED` 复核，而不是只看命令输出。
  3. 优先参考 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/shizuku/PermissionManager.java:22-51` 的 `IPermissionManager.grantRuntimePermission` 路径，或保留 root/Shizuku `pm grant` 但必须校验结果。
- **置信度**：**已确认**（静态权限模型与调用链确定）。

### P0-2 模式切换只写“用户偏好”，HyperOS 不保证 active mode；且无读回校验

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayConfig.java:83-90`；`lumen-project/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java:172-203`；`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:505-520`；`lumen-project/CHANGELOG.md:15`。
- **触发条件**：在显示详情页点任意一个 `getSupportedModes()` 模式按钮，或点“恢复默认模式”。
- **根因**：`DisplayConfig.setModePref()` 唯一实现是 `ShizukuBridge.setPreferredMode()`，后者通过 `ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display"))` 以 **shell UID** 调用 `IDisplayManager.setUserPreferredDisplayMode()`。这个 API 的语义只是“用户偏好投票”，不是“立即切换 active mode”：
  1. `LocalDisplayAdapter` 会在 `mSupportedModes` 中用 `findMode(width,height,refreshRate)` **精确匹配**；宽/高/刷新率任何一项没有精确命中，就会得到 `INVALID_MODE_ID`，`DisplayModeDirector` 不会产生用户偏好投票，active mode 不变。
  2. `ShizukuBridge.setPreferredMode()` 的 3 参数分支固定传 `storeMode=false`，即使匹配成功也不会持久化（下次重启丢失）。
  3. 本机 HyperOS 4 实测：`cmd display set-user-preferred-display-mode 1800 2880 144.00002 0 true` 返回 rc=0，`get-user-preferred-display-mode` 也显示 144，但 `get-active-mode` 仍是 **Mode 4 @ 60Hz**；`power-reset 0` 后仍 60Hz。`refreshRateOverride` 只影响按 UID 的渲染帧率，不会切物理 mode。
  4. `ShizukuBridge.call()` 只要 binder 不抛异常就返回 `OK`，无法发现“偏好写入了但 active 没变”。
- **证据**：

```java
// DisplayConfig.java:83-90：只走 Shizuku shell
public static String setModePref(int displayId, int modeId, int width, int height, float refresh) {
    return ShizukuBridge.setPreferredMode(displayId, modeId, width, height, refresh);
}
public static String resetModePref(int displayId) {
    return ShizukuBridge.resetPreferredMode(displayId);
}
```

```text
$ cmd display set-user-preferred-display-mode 1800 2880 144.00002 0 true
rc=0
$ cmd display get-user-preferred-display-mode 0
User preferred display mode: 1800 2880 144.00002
$ cmd display get-active-mode 0
Mode ID: 4, Resolution: 1800x2880, Refresh Rate: 60.00 Hz
```

- **修复建议**：
  1. `setPreferredMode` 改为传入 **`getSupportedModes()` 中原始 `Display.Mode` 对象**（或其精确 W/H/R），不要用反射重新构造；`storeMode=true`（Android 17 三参数版本）。
  2. 写入后必须读回两层值：`get-user-preferred-display-mode`（偏好）和 `get-active-mode`/`dumpsys display`（active）；只有 active 改变才向用户报成功。
  3. 若 HyperOS 只接受偏好、不接受 active（本机内置屏即如此），UI 明确显示“偏好已设置，当前系统动态刷新仍为 60Hz”，不要承诺立即切换；外接屏则先用 `get-supported-modes` 原样选模式再测。
  4. **不要**把 `setUserPreferredDisplayMode` 迁到应用进程来“绕过”：`MODIFY_USER_PREFERRED_DISPLAY_MODE` 是 signature 权限，普通 App 即使有 `WRITE_SECURE_SETTINGS` 也不一定持有；shell/Shizuku 才是正确调用身份。
- **置信度**：**已确认**（本机 `cmd display` 实测 + AOSP 17 `LocalDisplayAdapter.findMode()`/`DisplayModeDirector` 语义；外接屏是否同样受 vendor 策略限制待复测）。

### P0-3 “自定义分辨率”误用 `setForcedDisplaySize`：只改逻辑尺寸，改不了 HDMI 物理时序

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayConfig.java:26-34`；`lumen-project/core/src/main/java/dev/lumen/core/display/WindowManagerBridge.java:50-56`；`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:523-547`；`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayRepository.java:69-78`。
- **触发条件**：在“自定义分辨率（直接输入宽×高，任意数值）”输入 1920×1080 / 2560×1440 等并点“应用”；用户期望 HDMI 显示器物理分辨率变化。
- **根因**：这里调用的是 `IWindowManager.setForcedDisplaySize(displayId, w, h)`。它是 WindowManager 的**逻辑分辨率覆盖**：只修改 `DisplayInfo.logicalWidth/logicalHeight` 及应用布局尺寸，SurfaceFlinger 再把内容缩放到当前物理面板；它不会向 HDMI 链路/显示器发送新的 EDID/DP 时序。真正能改变物理输出模式的是 `IDisplayManager.setUserPreferredDisplayMode()`（且只能在 `getSupportedModes()` 已上报的模式中选择，不能创建任意 W×H）。因此“任意数值”在物理层面不可能生效；如果显示器/DP Alt Mode 只有 4K@30，也无法通过 App 变成 4K@60。
- **证据**：

```java
// DisplayConfig.java:26-34：自定义宽高直接走 setForcedDisplaySize
public static String setSize(int displayId, int w, int h) {
    String g = Permissions.ensureWriteSecureSettings();
    String r = WindowManagerBridge.setForcedSize(displayId, w, h);
    if (r.startsWith("OK")) return g + " | " + r;
    String r2 = ShizukuBridge.setForcedSize(displayId, w, h);
    return g + " | app:" + r + " | shizuku:" + r2;
}
```

```java
// DisplayRepository.java:69-78：当前值取的是 Display.Mode 物理尺寸，不是 logicalWidth/Height
Display.Mode m = d.getMode();
if (m != null) {
    i.width = m.getPhysicalWidth();
    i.height = m.getPhysicalHeight();
    i.refresh = m.getRefreshRate();
}
```

- **修复建议**：
  1. UI 文案改为“逻辑分辨率 / 缩放尺寸（不改变 HDMI 物理输出）”；另设“显示模式”只列 `getSupportedModes()` 并显示物理宽高/刷新率。
  2. 自定义宽高只作为 `setForcedDisplaySize` 的输入，并在应用后读取 `Display.getWidth()/getHeight()` 验证逻辑值；物理值继续显示 `Display.Mode`。
  3. 若产品目标真的是改 HDMI 物理分辨率：只能选择显示器支持的模式并走 `DisplayManager.setUserPreferredDisplayMode`；不支持的模式要明确提示“显示器/DP 链路上报不支持”，不要承诺任意值。
- **置信度**：**已确认**（API 语义确定；“HyperOS 上外部屏忽略”为高概率，需真机验证具体机型）。

### P0-4 `MirrorService` 未注册 `MediaProjection.Callback`，Android 14+/17 创建虚拟屏必抛异常

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt:48-58`（获取 projection 后没有注册 callback）；`:73-82`（直接 `createVirtualDisplay`）；参考实现 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/MediaProjectionService.java:40-49`。
- **触发条件**：任意一次点击“镜像这块屏 → 显示器”，用户同意录屏后，`SurfaceView` 的 `surfaceCreated` 执行时。
- **根因**：Android 14（API 34）起，targetSdk ≥ 34 的应用必须在调用 `MediaProjection.createVirtualDisplay()` **之前**调用 `MediaProjection.registerCallback()`，否则 `createVirtualDisplay()` 抛 `IllegalStateException: Must register a callback before starting capture`。Lumen 的 `MirrorService` 从 `getMediaProjection()` 到 `createVirtualDisplay()` 之间没有任何 `registerCallback`；异常发生在 `SurfaceHolder.Callback.surfaceCreated`（主线程），导致 `MirrorService` 崩溃/停止，而 UI 早已显示“镜像已开启 → 外接屏 X”。这与“能投屏但每次报错”高度吻合。
- **证据**：

```kotlin
// MirrorService.kt:48-58：获取 projection，没有 registerCallback
val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
val mp = try { mpm.getMediaProjection(code, data) } catch (t: Throwable) { null }
...
projection = mp
```

```kotlin
// MirrorService.kt:72-82：surfaceCreated 直接 createVirtualDisplay
override fun surfaceCreated(h: SurfaceHolder) {
    virtualDisplay = mp.createVirtualDisplay(
        "lumen-mirror",
        metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        h.surface, null, null
    )
}
```

```java
// 参考实现 MediaProjectionService.java:40-49：先注册 callback
State.getMediaProjection()
    .registerCallback(
        new MediaProjection.Callback() {
          @Override public void onStop() { super.onStop(); State.log("MediaProjection onStop callback"); }
        }, null);
```

- **修复建议**：在 `getMediaProjection()` 成功后立刻注册 callback（主线程 Handler），在 `onStop` 中释放 `virtualDisplay`、`dismiss()` Presentation 并 `stopSelf()`；并给 `createVirtualDisplay` 包 try/catch 上报错误。
- **补充**：`startForegroundCompat()` 在第 39 行先于 `getMediaProjection()` 调用，这一点是**正确**的（Android 14 要求先有 mediaProjection 类型前台服务，才能 `getMediaProjection`），修复时不要把它挪到后面。
- **置信度**：**已确认**（Android 14+ 平台契约）。

## 五、P1 问题

### P1-1 `Permissions` 把非空输出当授权成功，可能掩盖真实失败

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/shizuku/Permissions.java:19-20`、`:31-43`、`:48-59`。
- **触发条件**：`pm grant` 失败但输出不含 `exception`/`error`/`denied` 关键字（例如 `not found`、`Unknown permission` 的变体），或应用实际包名与硬编码不一致。
- **根因**：成功判断是“输出非空且不含三个关键词就视为成功”，不是进程退出码/权限复核；`granted` 静态缓存后不再检查。这样 P0-1 的失败会先被误报成 `grant:root:...`，用户之后仍然看到 `SecurityException`，日志和 UI 的结论互相矛盾。
- **证据**：`Permissions.java:31-42` 的 `!low.contains("exception") && !low.contains("error") && !low.contains("denied")` 分支。
- **修复建议**：用 `Process.waitFor()` 的退出码 + `context.checkSelfPermission(WRITE_SECURE_SETTINGS)` 双重确认；包名用 `context.getPackageName()`；失败时不要设置 `granted=true`；记录 stderr。
- **置信度**：**已确认**（代码逻辑）。

### P1-2 `DisplayRepository` 用 `Display.Mode` 物理尺寸当当前分辨率，forced size 永远显示旧值

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayRepository.java:69-78`；展示处 `HomeScreen.kt:409`、`:495`。
- **触发条件**：`setForcedDisplaySize(1920,1080)` 成功后调用 `refresh()`；或用户切换模式后再进入详情页。
- **根因**：`d.getMode()` 返回的是当前**物理显示模式**，不是 `setForcedDisplaySize` 后的逻辑尺寸。`Display.getWidth()/getHeight()` 才会反映 forced 的逻辑宽高；代码优先取 `Display.Mode.getPhysicalWidth/Height`，因此即使系统底层已经按 1920×1080 合成，详情页仍显示 2560×1440/4K。`DisplayDetailScreen` 的“当前”标记和“当前：…”文本也都基于这个旧值。
- **证据**：`DisplayRepository.java:69-78`（见 P0-3 证据）；`HomeScreen.kt:495` 使用 `d.width/d.height`。
- **修复建议**：`Info` 增加 `logicalWidth/logicalHeight` 与 `physicalWidth/physicalHeight`；当前信息显示 logical，模式列表显示 physical；刷新时同时读取两者。
- **置信度**：**已确认**（API 语义）。

### P1-3 8 秒回滚的 pending key 只含 displayId，重复点同一项不重置计时，单全局 pending 还会取消其他屏的回滚

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:99`（`var pending by remember`）、`:197-210`（`LaunchedEffect(pending)`）、`:507-509`、`:543-545`、`:572`、`:581`。
- **触发条件**：① 8 秒内连续点同一块屏的同一个模式/尺寸/DPI/旋转（例如先点 4K@30 再点 4K@30，或点两次 1080p）；② 8 秒内先操作显示 A，再操作显示 B。
- **根因**：pending 字符串只有 `"mode:${d.id}"` / `"size:${d.id}"` / `"density:${d.id}"` / `"rotation:${d.id}"`，不包含操作序号或目标值。Compose 的 `mutableStateOf` 对相同 String 使用结构相等，赋相同值不会触发重组，`LaunchedEffect(pending)` 的 key 不变→旧的 `delay(8000)` 继续，第二次点击不会重置计时；另外全局只有一个 `pending`，操作显示 B 时 key 改变会取消显示 A 的 LaunchedEffect，A 的改动永远不会回滚。
- **证据**：

```kotlin
// HomeScreen.kt:99
var pending by remember { mutableStateOf<String?>(null) }

// HomeScreen.kt:197-210
LaunchedEffect(pending) {
    val p = pending ?: return@LaunchedEffect
    delay(8000)
    if (pending == p) {
        val id = p.substringAfter(':').toInt()
        when { ... }
        pending = null
    }
}

// HomeScreen.kt:507-508
onRunCmd { DisplayConfig.setModePref(d.id, mode.modeId, mode.width, mode.height, mode.refresh) }
onPending("mode:${d.id}")
```

- **修复建议**：改成 `data class Pending(val seq: Long, val displayId: Int, val kind: Kind, val token: String)`，每次点击 `seq++` 并 `LaunchedEffect(pending?.seq)`；按显示/操作分别维护 Job 或 Map；`onKeep` 精确清除对应项。
- **置信度**：**已确认**（Compose 状态语义）。

### P1-4 命令异步/失败也先启动 8 秒计时，回滚可能覆盖上一次正常设置

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:130-136`（`runCmd` 异步）、`:197-210`（计时器）、`:507-509`、`:539-545`、`:570-572`、`:581`。
- **触发条件**：命令执行慢（root `su`/Shizuku binder 卡顿）或直接失败；用户点击后马上开始计时。
- **根因**：`onRunCmd {}` 只是 `scope.launch { ... }`，`onPending(...)` 在点击回调里同步执行，二者没有返回值/成功回调。即使 `DisplayConfig.setModePref` 返回 `ERR ...`，8 秒后仍会执行 `resetModePref`；如果用户在这期间刚设置好一个正常参数，会被自动“恢复”掉。命令若超过 8 秒，回滚还会与仍在执行的应用命令并发。
- **证据**：`HomeScreen.kt:130-136` 没有返回 Boolean；`HomeScreen.kt:507-508` 先 `onRunCmd` 后立刻 `onPending`。
- **修复建议**：把 `runCmd` 改为 `suspend fun runCmd(block: suspend () -> String): String`，成功且读回校验通过后才启动计时；失败不启动，并提示具体错误；用 `Job` token 取消过期回滚。
- **置信度**：**已确认**。

### P1-5 操作成功/点“保留”后不 refresh，界面永远显示旧参数

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:130-136`、`:195`（只有首次 `LaunchedEffect(Unit) { refresh() }`）、`:250`（`onKeep = { pending = null }`）。
- **触发条件**：任何分辨率/DPI/旋转操作成功后；或点“保留”。
- **根因**：`runCmd` 只更新 `log`/Toast，不调用 `refresh()`；`onKeep` 只清 pending，不刷新；详情页的 `d` 来自 `displays` 状态，所以即使系统已生效，UI 仍显示旧值。用户看到“当前：旧分辨率”，自然认为“改不了”。
- **证据**：

```kotlin
// HomeScreen.kt:130-136：runCmd 只写 log，不 refresh
fun runCmd(block: () -> String) {
    scope.launch { val r = runCatching(block).getOrElse { "ERR $it" }.trim(); log = r }
}
// HomeScreen.kt:195：只有首次进入刷新
LaunchedEffect(Unit) { refresh() }
// HomeScreen.kt:250：保留只清 pending
onKeep = { pending = null }
```

- **修复建议**：所有 `DisplayConfig.*`/`DisplayConfig.reset*` 成功后调用 `refresh()`；`onKeep` 也刷新；如果不用整页刷新，至少在应用后重新读取该 display 的 `Display.Mode`、`getWidth/getHeight`、`densityDpi`。
- **置信度**：**已确认**。

### P1-6 8 秒回滚只存在 Composable `remember` 中，Activity 重建/进程死亡即失去保护

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:99`、`:197-210`。
- **触发条件**：应用分辨率/DPI/旋转后 8 秒内旋转平板、切换多任务、系统回收进程或崩溃。
- **根因**：`pending` 是 `remember`（非 `rememberSaveable`/ViewModel/持久化），`LaunchedEffect` 随 Composition 销毁而取消；变化已写入系统 `Settings`/WindowManager，但回滚任务丢失，坏参数会永久保留，严重时黑屏/无法操作。
- **证据**：

```kotlin
// HomeScreen.kt:99
var pending by remember { mutableStateOf<String?>(null) }
// HomeScreen.kt:197-210
LaunchedEffect(pending) { val p = pending ?: return@LaunchedEffect; delay(8000); if (pending == p) { ...; pending = null } }
```

- **修复建议**：将“应用 + 8 秒看门狗”移到前台服务/`AlarmManager`/`WorkManager` 并持久化原始参数；至少用 `ViewModel` + `SavedStateHandle` 保证 Activity 重建；进程死亡时用启动时的 watchdog 恢复。
- **置信度**：**高概率**（取决于是否发生 Activity 重建；代码语义确定没有持久化）。

### P1-7 `MirrorService` 虚拟屏尺寸/DPI 使用 Service 的 `resources.displayMetrics`，不是外接屏

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt:66-82`（关键 `:68`），`surfaceChanged` 空实现 `:85`。
- **触发条件**：外接显示器分辨率/DPI 与平板不同（几乎所有情况，例如平板 3200×2136@320dpi → HDMI 1920×1080@160dpi）。
- **根因**：`Presentation` 是 `Dialog` 子类，本身没有 `resources` 属性；这里未加限定的 `resources` 解析到外层 `MirrorService.resources`（平板默认屏），所以 `metrics.widthPixels/heightPixels/densityDpi` 是平板的。虚拟屏按平板尺寸/密度创建，再被 `SurfaceView` 缩放到 HDMI，造成画面比例错误、文字过大/过小、触摸坐标偏移；`surfaceChanged` 完全空实现，旋转/模式变化也不会纠正。
- **证据**：`MirrorService.kt:68` `val metrics = resources.displayMetrics`；`:75-77` 使用 `metrics.widthPixels/heightPixels/densityDpi`；`:85` `surfaceChanged(...) {}`。
- **修复建议**：用 `display.getMode()` 的 `getPhysicalWidth/Height` 和 `getRefreshRate()`，或 `createDisplayContext(display).resources.displayMetrics`；在 `surfaceChanged` 中按 `width/height` 重建或更新虚拟屏；保持 `Presentation` 与目标显示密度一致。
- **置信度**：**已确认**（Kotlin 作用域；实际显示效果高概率）。

### P1-8 `createScreenCaptureIntent()` 未固定整屏；AUTO_MIRROR/Presentation 无法弥补单应用选择

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt:73-82`（`:78` `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`）；`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:188-192`（`createScreenCaptureIntent()`）；参考实现 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/job/CreateVirtualDisplay.java:54-68`、`:79`（Android 17 projection-backed display 仅镜像、不能承载任务）。
- **触发条件**：Android 14+ 用户选择“单个应用”屏幕共享；或产品希望“整屏复制”但用户实际选了一个 App。
- **根因**：`MediaProjectionManager.createScreenCaptureIntent()` 在 Android 14+ 默认让用户选择“整块屏幕/单个应用/窗口”，Lumen 没有传 `MediaProjectionConfig.createConfigForDefaultDisplay()` 固定整屏，因此镜像源不确定。`AUTO_MIRROR` 本身是 `MediaProjection.createVirtualDisplay()` 的标准 flag（Google 的屏幕捕获示例也使用它），并不是“与 MediaProjection 不兼容”；`Presentation` 只是外接屏上的 surface 宿主，无法纠正 projection 捕获范围。真正的问题是：UI 文案承诺“镜像这块屏/整屏复制”，而 projection 可能只捕获单应用；Android 17 上 projection-backed virtual display 仅镜像、不能作为可承载任务的扩展工作区（参考实现 `CreateVirtualDisplay.java:79` 注释）。
- **证据**：

```kotlin
// MirrorService.kt:73-82：AUTO_MIRROR 是标准投影 flag，但尺寸又取自错误 metrics（见 P1-7）
virtualDisplay = mp.createVirtualDisplay(
    "lumen-mirror",
    metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
    h.surface, null, null
)
```

```java
// 参考实现 CreateVirtualDisplay.java:79：Android 17 projection-backed display 仅镜像
// projection-backed displays are mirror-only on android 17, can't host tasks
```

- **修复建议**：Android 14+ 使用 `MediaProjectionManager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())` 固定整屏；如果产品要“单应用镜像”，在 UI 明确选择并接受只显示该应用；`Presentation` 继续作为 surface 宿主即可，不要把它当第二个虚拟屏。若目标是把外接屏作为扩展工作区，不要走 MediaProjection，应使用 `DisplayManager` 的 `VIRTUAL_DISPLAY_FLAG_PUBLIC`/系统扩展显示路径（并确认 `canHostTasks`）。
- **置信度**：**高概率**（`createScreenCaptureIntent` 的 14+ 行为确定；具体用户选择与显示效果需真机验证）。

### P1-9 `FloatingBallService.resolveExternalId` 未排除虚拟屏

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/overlay/FloatingBallService.kt:71-81`。
- **触发条件**：悬浮球启动时 `EXT_ID` 缺失/为 -1（服务重建、从非详情入口启动），且当前存在 Lumen/系统的虚拟显示（尤其镜像服务创建的 “受管理的虚拟显示器”）；或虚拟屏在 `dm.displays` 中排在物理外接屏之前。
- **根因**：resolve 只判断 `displayId != 0` 和 `FLAG_PRESENTATION`，第二个兜底更是“任意非 0 displayId”，完全没有检查 `Display.getType()`/`TYPE_VIRTUAL`/`canHostTasks`。`DisplayRepository` 里已有虚拟屏过滤逻辑，但这里没有复用。结果可能把键鼠绑到虚拟屏 id（旧版 changelog v0.15 已记录过该症状），指针落入不可见屏幕。
- **证据**：`FloatingBallService.kt:75-77`：
  ```kotlin
  (ds.firstOrNull {
      it.displayId != 0 && (it.flags and android.view.Display.FLAG_PRESENTATION) != 0
  } ?: ds.firstOrNull { it.displayId != 0 })?.displayId ?: -1
  ```
- **修复建议**：抽出与 `DisplayRepository` 共用的 resolver：优先 `type == TYPE_EXTERNAL` 且 `canHostTasks == true`，明确排除 `TYPE_VIRTUAL`；显示变化时重新解析并校验 `extId` 仍存在。
- **置信度**：**高概率**（代码路径确定，触发需虚拟屏同时存在）。

### P1-10 悬浮球长按恢复后 `ACTION_UP` 又执行 toggle

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/overlay/FloatingBallService.kt:162-205`（长按注册 `:170-174`，`ACTION_UP` `:194-200`）。
- **触发条件**：按住悬浮球超过 650ms 再松开（长按恢复平板）。
- **根因**：长按 Runnable 执行 `longPress = null; restoreNow()`；但 `ACTION_UP` 里 `longPress?.let { removeCallbacks }` 已经为空，随后 `if (!moved) { v.performClick(); toggle() }` 仍会执行。效果是先恢复键鼠到平板，又立刻切回外接屏，用户感觉长按无效/悬浮球乱跳。
- **证据**：`:171-173` 的 `Runnable { longPress = null; restoreNow() }` 与 `:197-200` 的 `if (!moved) { v.performClick(); toggle() }`。
- **修复建议**：增加 `longPressConsumed` 标志，长按触发时置 true，`ACTION_UP` 检测到后只重置并 `return true`，不调用 `toggle()`；或改用 `GestureDetector` 的 `onLongPress` + `onSingleTapUp`。
- **置信度**：**已确认**（事件顺序确定）。

### P1-11 `FloatingBallService.toggle` 在主线程执行 `isOnExternal`（root `su dumpsys input`），易 ANR

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/overlay/FloatingBallService.kt:99-104`；`lumen-project/core/src/main/java/dev/lumen/core/input/InputRouter.java:112-139`；`lumen-project/core/src/main/java/dev/lumen/core/shell/RootShell.java:15-35`。
- **触发条件**：点悬浮球时 root 授权慢、`su` 弹窗、`dumpsys input` 输出很大或系统繁忙。
- **根因**：`toggle()` 在触摸回调/主线程调用 `InputRouter.isOnExternal()`，后者同步 `RootShell.exec("dumpsys input")`，内部 `ProcessBuilder("su")` + 逐行读取 + `p.waitFor()` 无超时；主线程被阻塞超过 5 秒即 ANR，悬浮球和整个 App 无响应。
- **证据**：`FloatingBallService.kt:99-103` 直接调用；`RootShell.java:18-31` 同步等待。
- **修复建议**：把 `isOnExternal`、`bind/restore` 整段放入后台线程/协程；`RootShell.exec` 增加超时（`p.waitFor(timeout, TimeUnit)`）和进程销毁；优先用 Shizuku `IInputManager` 查询关联，避免每次 `su dumpsys`。
- **置信度**：**已确认**（阻塞路径）；ANR 为高概率。

### P1-12 `isOnExternal` 只支持 root；Shizuku-only 设备方向判断永远错，无法切回

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/input/InputRouter.java:112-139`；`lumen-project/app/src/main/java/dev/lumen/screen/overlay/FloatingBallService.kt:99-104`。
- **触发条件**：设备没有 root，但已授权 Shizuku（README 明确 F3 支持 Shizuku 或 root）；用户点悬浮球想从外接屏切回平板。
- **根因**：`isOnExternal()` 只执行 `RootShell.exec("dumpsys input")`。没有 root 时 `RootShell.exec` 返回 `ERR...` 或空，方法返回 `false`；`toggle()` 中 `target = !onExt` 得到 `true`，于是再次执行 `bindAllExternalToDisplay`，而不是 `restoreAll`。用户反复点都停在“绑定到外接屏”，只能长按救回。
- **证据**：`InputRouter.java:115-118` 直接 `RootShell.exec`；`RootShell.java:18` `new ProcessBuilder("su")` 失败时返回 `"ERR: ..."`；`FloatingBallService.kt:104` `val target = !onExt`。
- **修复建议**：用 Shizuku `IInputManager`/`IDisplayManager` 查询当前 input device 的 display uniqueId 关联，或通过 Shizuku user service 执行 `dumpsys input`；没有 root/Shizuku 时不要用 `false` 猜测方向，至少回退到本地 `bound` 状态并给用户明确提示。
- **置信度**：**已确认**（代码路径）。

### P1-13 `restoreAll` 在 internal uniqueId 为空时仍移除关联，键鼠被搁浅

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/input/InputRouter.java:63-88`（关键 `:75-78`）；`uniqueIdOf` `:141-168`。
- **触发条件**：`Display.getUniqueId()` 被 HyperOS 隐藏 API 拦截，且没有 root 走 `dumpsys display` 兜底（Shizuku-only 设备）。
- **根因**：`uniqueIdOf(ctx, Display.DEFAULT_DISPLAY)` 返回空字符串时，`restoreAll` 仍然执行 `removeUniqueIdAssociationByDescriptor(dev.getDescriptor())`，但因为 `internalUid` 为空而不 `add...`。CHANGELOG v0.16 已说明 HyperOS 上“仅移除关联不足以复位”，结果指针/键鼠可能消失或卡在不可见屏。日志还打印 `restored ...`，误导用户。
- **证据**：`InputRouter.java:75-78`：
  ```java
  im.removeUniqueIdAssociationByDescriptor(dev.getDescriptor());
  if (internalUid != null && !internalUid.isEmpty()) {
      im.addUniqueIdAssociationByDescriptor(dev.getDescriptor(), internalUid);
  }
  ```
- **修复建议**：通过 Shizuku `IDisplayManager.getDisplayInfo(0).uniqueId` 获取内屏 uniqueId（参考 `ServiceUtils.getDisplayManager().getDisplayInfo`），而不是只靠 `Display.getUniqueId`；为空时**不要先 remove**，直接返回错误；成功/失败要用实际结果区分。
- **置信度**：**高概率**（取决于设备是否拦截 `getUniqueId`；代码路径确定）。

### P1-14 `LaunchOnDisplay` 只用 root `am start --display`，无 ActivityOptions/Shizuku 回退，失败不回报

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/LaunchOnDisplay.java:14-17`；调用 `HomeScreen.kt:138-148`；参考实现 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/shizuku/ServiceUtils.java:192-237`。
- **触发条件**：F2 单应用投放；无 root、root 被拒、目标 Activity 不支持多显示屏/固定竖屏、displayId 已失效、Android 17 多显示屏启动策略收紧。
- **根因**：`LaunchOnDisplay.launch()` 固定执行 `su -c "am start --display ... --user 0 -n pkg/cls"`。`am start` 是 shell 命令，App 没有 root 时直接失败；它也不设置 `ActivityOptions.setLaunchDisplayId` 和 `setLaunchWindowingMode(WINDOWING_MODE_FULLSCREEN)`（参考实现正是用后者把应用全屏放到外接屏），在 Android 13+/17 上对不可调整大小或已有 task 的 Activity 可能落回默认屏。`RootShell.exec` 只返回文本，不检查退出码，UI 无法判断“Activity not started”这类错误。
- **证据**：

```java
// LaunchOnDisplay.java:14-17
public static String launch(int displayId, String pkg, String cls) {
    return RootShell.exec(
            "am start --display " + displayId + " --user 0 -n " + pkg + "/" + cls);
}
```

```java
// 参考实现 ServiceUtils.java:192-203：public ActivityOptions + setLaunchDisplayId
Intent launchIntent = packageManager.getLaunchIntentForPackage(packageName);
launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
ActivityOptions options = ActivityOptions.makeBasic();
options.setLaunchDisplayId(targetDisplayId);
context.startActivity(launchIntent, options.toBundle());
```

- **修复建议**：主路径改用 `ActivityOptions.makeBasic().setLaunchDisplayId(displayId)`（API 26+ 公开 API；不可用时再用 Shizuku `IActivityTaskManager.startActivity` + `ActivityOptionsHidden.setLaunchWindowingMode(FULLSCREEN)`）；校验 `displayId` 对应 `Display` 存在；检查 `am` 输出/返回码并提示；参数用 `sh -c` 安全转义或直接不用 shell。
- **置信度**：**已确认**（root-only 路径）；Android 17 失败场景为高概率。

### P1-15 `AudioRoute` 调用 `@SystemApi setPreferredDeviceForStrategy`，缺少 `MODIFY_AUDIO_ROUTING`，永远失败

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/AudioRoute.java:26-76`（关键 `:44-72`）；Manifest 未声明 `android.permission.MODIFY_AUDIO_ROUTING`。
- **触发条件**：点“音频→外接”“音频→平板”。
- **根因**：`AudioManager.setPreferredDeviceForStrategy(AudioProductStrategy, AudioDeviceAttributes)` 是系统 API，要求 `android.permission.MODIFY_AUDIO_ROUTING`（signature/privileged 级）；普通 App 没有，manifest 也没声明/通过 Shizuku 授予。`AudioProductStrategy`、`AudioDeviceAttributes` 也是隐藏类，hidden API bypass 不一定覆盖。结果每次抛 `SecurityException`/`NoSuchMethodException`，catch 后只显示“应用内切换失败”，功能实际不可用。
- **证据**：`AudioRoute.java:71-72`：
  ```java
  Method m = AudioManager.class.getMethod("setPreferredDeviceForStrategy", aps, ada);
  m.invoke(am, strategy, attrs);
  ```
- **修复建议**：要么声明 `MODIFY_AUDIO_ROUTING` 并通过 Shizuku/root 授权；要么通过 Shizuku `IAudioService` 的 `setPreferredDeviceForStrategy` 以 shell UID 调用（参考实现已保留 `IAudioService` stub）；同时按 `AudioProductStrategy` 的 media 策略选择，而不是默认 `strategies.get(0)`；`AudioDevices` 需覆盖 `TYPE_USB_DEVICE`/`TYPE_USB_HEADSET`/`TYPE_HDMI_ARC` 等外接类型。
- **置信度**：**已确认**（权限要求）；具体 Shizuku 路径需真机验证。

### P1-16 所有显示 API 只按“无异常”判成功，无读回校验，HyperOS 静默忽略也显示 OK

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/WindowManagerBridge.java:34-47`；`lumen-project/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java:76-90`；`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayConfig.java:26-90`；`ShizukuBridge.java:172-203`。
- **触发条件**：HyperOS 对 `setForcedDisplaySize`/`setForcedDisplayDensityForUser`/`setUserPreferredDisplayMode` 静默忽略；或调用返回 void 的 API。
- **根因**：`WindowManagerBridge.call()` 只捕获 `InvocationTargetException` 并返回 `"OK " + name`；`ShizukuBridge.call()` 甚至忽略返回值；`DisplayConfig` 以 `r.startsWith("OK")` 作为成功。对于 void 方法无法知道系统是否真的应用；对于 `setUserPreferredDisplayMode` binder 也可能静默 no-op。于是 Toast/日志显示成功，实际屏幕没变化——这正是“操作每次都报错/没反应”的矛盾来源。
- **证据**：

```java
// WindowManagerBridge.java:40-41
Object ret = m.invoke(obj, args);
return "OK " + name + (ret instanceof Boolean ? ("=" + ret) : "");
```

```java
// ShizukuBridge.java:82-83：invoke 结果被丢弃
m.invoke(obj, args);
return "OK " + name;
```

- **修复建议**：对每个操作定义读回字段：`Display.getWidth()/getHeight()`、`Display.getMode()`、`Display.getRotation()`、`DisplayMetrics.densityDpi`；延迟 200–500ms 后读取并比较期望值；不一致返回 `ERR mismatch`，并触发回滚/重试；不要用“无异常”作为成功。
- **置信度**：**已确认**（代码逻辑）。

### P1-17 `HiddenApiBypass` 在 `onCreate` 才注入而非 `attachBaseContext`，Android 17 冷启动/早期 hidden API 访问可能已失败

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/MainActivity.kt:20-25`；参考实现 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/MainActivity.java:127-138`。
- **触发条件**：冷启动、ShizukuProvider 初始化、Compose 初始化或任何在 `MainActivity.onCreate` 之前发生的隐藏 API 访问；Android 17 对非 SDK 接口更严格时。
- **根因**：Lumen 在 `onCreate()` 内、`super.onCreate()` 之后才调用 `HiddenApiBypass.addHiddenApiExemptions("L")`。但 `ShizukuProvider` 是 ContentProvider，通常在 Application/Activity 之前初始化；`WindowManagerGlobal`、`IWindowManager$Stub`、`Display.getType`、`AudioProductStrategy` 等隐藏 API 可能在更早的类加载/验证阶段被访问。参考实现把 `HiddenApiBypass.addHiddenApiExemptions("")` 放在 `attachBaseContext()`（`MainActivity.java:127-138`），这是正确时机。`HiddenApiBypass 6.1` 对 SDK 37 的支持也需验证。
- **证据**：

```kotlin
// MainActivity.kt:20-25：在 onCreate 内、setContent 前才注入
try {
    org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("L")
} catch (t: Throwable) { /* ignore */ }
```

参考实现 `MainActivity.java:127-138` 则在 `attachBaseContext()` 中调用 `HiddenApiBypass.addHiddenApiExemptions("")`。

- **修复建议**：把 hidden API 豁免移到 `Application.attachBaseContext()` 或 `MainActivity.attachBaseContext()` 的最前面；升级到支持 Android 17 的 HiddenApiBypass；失败时记录日志并降级到 Shizuku/Refine 的 API，不要吞掉异常。
- **置信度**：**高概率**（时机问题确定；SDK 37 实际拦截程度需真机验证）。

## 六、P2 问题

### P2-1 `POST_NOTIFICATIONS` 声明但从不请求，Android 13+ 镜像前台通知不可见

- **位置**：`lumen-project/app/src/main/AndroidManifest.xml:8`；`lumen-project/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt:99-114`。
- **触发条件**：Android 13+ 首次使用镜像；用户未收到通知权限请求。
- **根因**：全源码没有 `requestPermissions`/`RequestPermission` 调用；`POST_NOTIFICATIONS` 声明只让系统知道权限，不会自动弹出授权。前台服务仍可运行，但通知被隐藏，用户看不到“停止镜像”的控制入口；部分 ROM 会把隐藏通知的 FGS 视为异常并限制。
- **证据**：`AndroidManifest.xml:8` 仅有 `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />`；全源码检索不到 `requestPermissions`/`RequestPermission`。
- **修复建议**：在 `MainActivity` 启动镜像前用 `registerForActivityResult(ActivityResultContracts.RequestPermission())` 请求；拒绝时给出设置入口；`MirrorService` 通知增加 `stop` action。
- **置信度**：**已确认**（代码无请求调用）。

### P2-2 `FloatingBallService` 不是前台服务，`START_NOT_STICKY`，进程回收/后台限制后悬浮球消失

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/overlay/FloatingBallService.kt:31-69`（`:62` `return START_NOT_STICKY`）；`app/src/main/AndroidManifest.xml:32-34`。
- **触发条件**：App 退到后台、省电模式、系统内存回收、HyperOS 后台限制。
- **根因**：悬浮球只是普通 `Service` + `TYPE_APPLICATION_OVERLAY`，没有 `startForeground`/`foregroundServiceType`；系统可在进程被杀时直接移除悬浮窗，`START_NOT_STICKY` 也不会重建。
- **证据**：`FloatingBallService.kt:62` 返回 `START_NOT_STICKY`；`AndroidManifest.xml:32-34` 只声明普通 `<service>`，没有 `foregroundServiceType`。
- **修复建议**：改为前台服务（Android 14+ 使用 `specialUse` 或合适的 FGS 类型并声明对应权限/描述），或使用 `TYPE_ACCESSIBILITY_OVERLAY` 的无障碍方案；至少在 `onTaskRemoved`/`onDestroy` 保存状态并提示。
- **置信度**：**已确认**（服务声明与返回值）。

### P2-3 `FloatingBallService` 的 `bound` 标志在 bind 跳过/失败时仍置 true，UI 误报

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/overlay/FloatingBallService.kt:105-119`（`:111` `bound = target`）；`lumen-project/core/src/main/java/dev/lumen/core/input/InputRouter.java:35-38`（uniqueId 为空直接 return）。
- **触发条件**：外接屏 uniqueId 获取失败、`bindAllExternalToDisplay` 内部 `ERR`、没有可绑定的 external 设备。
- **根因**：`bound = target` 不看 `msg` 是否包含 `ERR`/“跳过绑定”；`bindAllExternalToDisplay` 在 uniqueId 为空时只返回字符串，不抛异常。UI 因此显示“◉ 已绑定”并 Toast 成功，实际没有绑定。
- **证据**：`FloatingBallService.kt:111` `bound = target`（未检查 `msg`）；`InputRouter.java:35-38` 在 uniqueId 为空时只 `return log.toString()`。
- **修复建议**：让 `InputRouter` 返回结构化结果（成功/跳过/失败 + 计数），`FloatingBallService` 只在 success 时置 `bound=true`；失败时保持原状态并显示具体原因。
- **置信度**：**已确认**。

### P2-4 `InputRouter` 只用 `addUniqueIdAssociationByDescriptor`，无 port/旧 API fallback（minSdk 29）

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/input/InputRouter.java:44-50`；`lumen-project/hidden-api-stub/src/main/java/android/hardware/input/IInputManager.java:26-38`；参考实现 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/job/InputRouting.java:53-102`。
- **触发条件**：Android 10/11 或某些 OEM 的 `IInputManager` 没有 `addUniqueIdAssociationByDescriptor`/`remove...`，或 descriptor 为空。
- **根因**：代码只 `try` 两个 descriptor 方法；异常被 per-device catch 后只记录 `bind fail`，没有像参考实现那样回退到 `addUniqueIdAssociation(inputPort, uniqueId)`、`addPortAssociation(inputPort, displayPort)`。minSdk 29 覆盖的旧设备上 F3 会整体失效。
- **证据**：`InputRouter.java:45-46` 只有 `removeUniqueIdAssociationByDescriptor` / `addUniqueIdAssociationByDescriptor` 两行，无 port fallback。
- **修复建议**：按参考实现顺序尝试 descriptor → port/uniqueId → port association；通过 `dumpsys input` 解析 `Descriptor:`/`Location:` 映射；按 `Build.VERSION.SDK_INT` 选择可用 API。
- **置信度**：**已确认**（缺少 fallback 代码）；具体机型可用性高概率。

### P2-5 `RootShell.exec` 读到 2000 行后停止读取仍 `waitFor`，长输出可阻塞

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/shell/RootShell.java:15-35`（关键 `:24-30`）。
- **触发条件**：`dumpsys input`/`dumpsys display` 输出超过 2000 行，或 `su` 进程持续写输出。
- **根因**：循环 `if (++n > 2000) break;` 后直接 `p.waitFor()`；子进程的 stdout 管道未被继续读取，缓冲区满后子进程阻塞，`waitFor` 永远等不到；调用方若在主线程（见 P1-11）会 ANR。
- **证据**：`RootShell.java:24-30`：循环 `if (++n > 2000) break;` 后仍执行 `p.waitFor();`。
- **修复建议**：不要 `break` 后等待；使用 `p.waitFor(timeout, TimeUnit)`，超时 `destroy()`；或者只读固定行数后主动关闭/销毁进程；最好通过 `head -n` 在 shell 侧限制输出（现有 Diag 已这样做，但 `isOnExternal` 没有）。
- **置信度**：**已确认**（管道/进程逻辑）。

### P2-6 `DisplayConfig` 自定义宽高/DPI 无范围校验，可设置极端值

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayConfig.java:26-34`、`:45-53`；`HomeScreen.kt:539-546`、`:570-573`。
- **触发条件**：用户输入 1×1、99999×99999、1 DPI 或 100000 DPI。
- **根因**：UI 只过滤数字并检查 `> 0`，`DisplayConfig` 没有 clamp/上限/合理性校验；`setForcedDisplaySize(1,1)` 或极端 DPI 可能让系统 UI 不可用、黑屏，而 8 秒回滚本身可能因进程/系统卡死而失败。
- **证据**：`HomeScreen.kt:542-544` 只判断 `w > 0 && hh > 0` 就调用 `DisplayConfig.setSize`；`DisplayConfig` 无任何范围 clamp。
- **修复建议**：按当前 `getBaseDisplaySize()` 的 0.25×–4× 或合理范围 clamp；DPI 限制 `120–640`（与 UI 一致）；应用前二次确认；对 internal display 禁止改到不可恢复的极端值。
- **置信度**：**已确认**。

### P2-7 `resetSize`/`resetModePref` 各自只清一部分，“恢复默认”不彻底

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayConfig.java:36-43`、`:55-62`、`:74-81`、`:88-90`；参考实现 `android-display-extend-main/app/src/main/java/io/github/jqssun/displayextend/job/ResetDisplayConfig.java:21-61`。
- **触发条件**：用户先改模式再改自定义尺寸/DPI/旋转，然后点某一个“恢复默认”。
- **根因**：`resetSize` 只 `clearForcedDisplaySize`；`resetDensity` 只清密度；`resetModePref` 只 `resetUserPreferredDisplayMode`；旋转只 `clearRotation`。没有任何“一键恢复全部显示配置”的路径，残留设置会继续影响显示，用户误以为恢复失败。
- **证据**：`DisplayConfig.java:36-43` 的 `resetSize` 只有 `clearForcedDisplaySize`；`:55-62` 的 `resetDensity` 只有 `clearForcedDisplayDensityForUser`。
- **修复建议**：增加 `resetAll(displayId)`，按参考实现依次清理 size/density/mode/rotation（每步独立 try + 汇总结果），UI 用“恢复全部默认”替代分散按钮。
- **置信度**：**已确认**。

### P2-8 `DisplayRepository.uniqueId` 永远为空、`parseCanHostTasks` 未使用；虚拟屏判定依赖隐藏 `getType`，失败时可能误判

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/DisplayRepository.java:84`（`i.uniqueId = ""`）、`:54-68`（type 反射 fallback）；`lumen-project/core/src/main/java/dev/lumen/core/util/DumpsysParser.java:34-49`（`parseCanHostTasks` 无调用）。
- **触发条件**：任何需要显示 uniqueId 的 F3/诊断逻辑；`Display.getType()` 被 HyperOS 拦截时。
- **根因**：`Info.uniqueId` 从来没被赋值；`parseCanHostTasks` 单元测试写了但生产代码未用。`Display.getType()` 反射失败时 fallback 仅用 `!present` 判断 virtual，若虚拟屏带 `FLAG_PRESENTATION` 就会被误判为 external，F2/F3 可选中虚拟屏。
- **证据**：`DisplayRepository.java:84` `i.uniqueId = "";`；`DumpsysParser.parseCanHostTasks`（`:34-49`）无生产调用。
- **修复建议**：通过 `Display.getUniqueId()`（带 try）或 Shizuku `IDisplayManager.getDisplayInfo(displayId).uniqueId` 填充；用 `DisplayInfo.type`/`canHostTasks` 而不是只靠 flags；把 `parseCanHostTasks` 接入虚拟屏过滤。
- **置信度**：**已确认**（字段未赋值）；虚拟屏误判为高概率。

### P2-9 `MainActivity` Shizuku 权限监听器只注册不注销；Settings 授权后立即 refresh 读不到结果

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/MainActivity.kt:27-38`；`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:283`。
- **触发条件**：Activity 因旋转/进程重建重复 `onCreate`；用户在设置页点“授权 Shizuku”后界面立即刷新。
- **根因**：`Shizuku.addRequestPermissionResultListener { ... }` 是匿名 listener，没有保存引用，也没有 `onDestroy` 的 `removeRequestPermissionResultListener`；重建会叠加多个 listener，Toast 重复。`onRequestShizuku` 调用 `requestPermission(1001)` 后立刻 `refresh()`，此时权限对话框还没返回，`shizukuOk` 仍为 false，用户以为授权失败。
- **证据**：`MainActivity.kt:28` `Shizuku.addRequestPermissionResultListener { ... }` 为匿名 listener，`onDestroy` 中无 remove 调用。
- **修复建议**：保存 listener 并在 `onDestroy` 移除；授权结果回调里再 `refresh()`；或在 `onResume` 复查 `Shizuku.checkSelfPermission()`。
- **置信度**：**已确认**。

### P2-10 `WindowManagerBridge`/`ShizukuBridge` 的 density 调用硬编码 `userId=0`

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/WindowManagerBridge.java:66-80`；`lumen-project/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java:108-121`。
- **触发条件**：应用运行在非 owner 用户（工作资料/多用户/访客），或系统把显示密度设置绑定到当前用户。
- **根因**：`setForcedDisplayDensityForUser(displayId, dpi, 0)` 和 `clearForcedDisplayDensityForUser(displayId, 0)` 固定用户 0；当前用户不是 0 时设置到错误用户，应用后当前用户看不到变化。
- **证据**：`WindowManagerBridge.java:68` `setForcedDisplayDensityForUser(..., 0)`；`:76` `clearForcedDisplayDensityForUser(..., 0)`。
- **修复建议**：用 `Process.myUserHandle()`/`UserHandle.getUserId(Process.myUid())` 获取当前用户；参考实现同样用了 0，但应在多用户产品中修正。
- **置信度**：**已确认**（硬编码）；多用户场景高概率。

### P2-11 当前快照缺少模块 `build.gradle`、`gradlew`，`local.properties` 指向 Windows SDK 路径

- **位置**：`lumen-project/settings.gradle:15-17`（include 三个模块）；`lumen-project/local.properties:1`；`lumen-project` 下 `app/`、`core/`、`hidden-api-stub/` 均无 `build.gradle`，根目录无 `gradlew`/`gradlew.bat`；`lumen-src/build.gradle:7-13` 是旧快照的 app 构建模板（compileSdk/targetSdk 37、minSdk 29），`lumen-src/build.gradle:47-58` 也没有当前源码所需的 Shizuku api/provider 与 `compileOnly project(':hidden-api-stub')` 配置。
- **触发条件**：按 README 执行 `:core:testDebugUnitTest` 或 `:app:assembleDebug`；Linux CI 使用 `./gradlew`。
- **根因**：快照不完整或同步遗漏；`local.properties` 的 `C:/Users/33887/AppData/Local/Android/Sdk` 在 Linux 上无效。即使补上模块 build 文件，还需确认 `core` 是否以 `api` 暴露 Shizuku 依赖、`hidden-api-stub` 是否 `compileOnly`。
- **证据**：`settings.gradle:15-17` include 三模块；`local.properties:1` `sdk.dir=C:/Users/33887/AppData/Local/Android/Sdk`。
- **修复建议**：从原工程恢复 `app/build.gradle`、`core/build.gradle`、`hidden-api-stub/build.gradle`、`gradlew`；`local.properties` 不提交，使用 `ANDROID_HOME`/`sdk.dir` 本机路径；CI 用 `chmod +x gradlew`。
- **置信度**：**已确认**（快照文件缺失）。

### P2-12 Shizuku 13.x 兼容性风险：`newProcess` 反射、`IInputManager.Stub`/`SystemServiceHelper` 绑定

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/shizuku/Permissions.java:67-86`；`lumen-project/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java:51-57`、`:61-65`。
- **触发条件**：Shizuku 版本升级（13.1.5 之后）导致 `Shizuku.newProcess` 被移除/改签名，或 `IInputManager`/`IDisplayManager` hidden interface 加载失败。
- **根因**：`Permissions.runViaShizuku` 通过 `Class.forName("rikka.shizuku.Shizuku").getDeclaredMethods()` 反射查找 3 参数 `newProcess`；`ShizukuBridge` 直接引用 `IInputManager.Stub.asInterface`、`SystemServiceHelper`/`ShizukuBinderWrapper` 等隐藏/库内部 API。这些 API 不在 Shizuku 稳定公开契约内；失败时 `Permissions` 只返回 `grant:failed`，F3 直接不可用。
- **证据**：`Permissions.java:67-81` 用 `Class.forName("rikka.shizuku.Shizuku")` 反射 `newProcess`；`ShizukuBridge.java:54` 直接 `IInputManager.Stub.asInterface`。
- **修复建议**：固定并测试 Shizuku 13.1.5 的实际 API（最好直接调用 `Shizuku.newProcess` 而不是反射），对 `newProcess` 不存在提供 `Shizuku.UserService` 的 AIDL 备选；用 `Shizuku.checkSelfPermission`、`pingBinder` 做前置检查；在 CI 加一个 Shizuku 版本矩阵。
- **置信度**：**需真机验证**（版本升级行为）。

### P2-13 内置屏 detail 也显示 F2/F3/镜像入口，F2 投放/镜像到 display 0 无意义且可能报错

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:253-254`；`:485-491`（F2）；`:608-636`（F3）；`:601`（镜像）；`lumen-project/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt:59-65`。
- **触发条件**：用户在概览点开“内置屏”（display 0）详情。
- **根因**：概览页的 `displays.filter { !it.virtual }` 包含 display 0；详情页没有按 `d.external` 隐藏 F2/F3/镜像入口。`toggleBall(0)` 把 0 当有效外部屏，`InputRouter.bindAllExternalToDisplay(..., 0)` 把外部键鼠绑到内屏；`startMirror(0)` 让 `Presentation` 使用默认显示，可能抛 `InvalidDisplayException` 或镜像自己。
- **证据**：`HomeScreen.kt:253-254` 无条件设置 `onToggleBall = { toggleBall(detail.id) }` 与 `onMirror = { startMirror(detail.id) }`；`:601` 无条件显示镜像按钮。
- **修复建议**：内置屏详情只保留显示信息/DPI（如允许），隐藏 F2/F3/镜像；`toggleBall` 对 `id <= 0` 拒绝或重新解析外接屏；`MirrorService` 明确校验 `displayId != Display.DEFAULT_DISPLAY`。
- **置信度**：**已确认**（UI 逻辑）。

### P2-14 没有 `DisplayManager.DisplayListener`/热插拔监听，接显示器后必须手动刷新

- **位置**：`lumen-project/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt:195`（只有初始 `LaunchedEffect(Unit) { refresh() }`）；`DisplayRepository` 无监听；`FloatingBallService` 无 `onDisplayChanged`。
- **触发条件**：App 已打开时插入/拔出 HDMI、扩展坞重新连接、显示器切换输入源。
- **根因**：没有注册 `DisplayManager.registerDisplayListener`，`displays` 列表和 `extId` 不会更新；用户必须手动点“刷新”，悬浮球可能仍指向已断开的 displayId。
- **证据**：`HomeScreen.kt:195` 只有 `LaunchedEffect(Unit) { refresh() }`；`DisplayRepository`、`FloatingBallService` 都没有 `registerDisplayListener`。
- **修复建议**：在 `DisposableEffect` 中注册/注销 `DisplayManager.DisplayListener`，显示变化时 `refresh()` 并通知 `FloatingBallService` 重新解析；服务内部监听 `onDisplayAdded/Removed/Changed`。
- **置信度**：**已确认**（无监听代码）。

### P2-15 `ShizukuBridge.setPreferredMode` 三参数分支固定 `storeMode=false`，“保留”不持久化

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java:191-195`；`HomeScreen.kt:250`（`onKeep = { pending = null }`）。
- **触发条件**：Android 17 上 `setUserPreferredDisplayMode` 是 3 参数版本；用户点“保留”。
- **根因**：`setter.invoke(dm, displayId, mode, false)` 总是 `storeMode=false`；`onKeep` 只清 pending，不把模式写入持久设置。重启/重新连接显示器后模式回退，用户感觉“8 秒保留没用”。
- **证据**：`ShizukuBridge.java:191-195`：`if (argc == 3) setter.invoke(dm, displayId, mode, false);`，`onKeep` 只 `pending = null`。
- **修复建议**：点击“保留”时用 `storeMode=true` 重新提交（或调用带持久化的公开 `DisplayManager.setUserPreferredDisplayMode`），并刷新 UI；在 pending 中保存原始模式。
- **置信度**：**高概率**（取决于具体 API 分支；需真机）。

### P2-16 `findMethod` 只按参数个数匹配、`setPreferredMode` 只支持 2/3 参数，Android 17 重载可能选错/失败

- **位置**：`lumen-project/core/src/main/java/dev/lumen/core/display/WindowManagerBridge.java:25-31`；`lumen-project/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java:67-74`、`:162-169`、`:177-195`。
- **触发条件**：Android 17/某个 HyperOS 版本新增同名重载，或 `Display.Mode` 构造签名变化。
- **根因**：`findMethod` 只看 `getParameterTypes().length == argc`，不校验参数类型，可能拿到错误重载并 `IllegalArgumentException`；`ShizukuBridge.setPreferredMode` 只处理 `argc==3` 或其它（包括 4）当成 2 参数调用，`Display.Mode` 重建时优先 3 参数构造会丢掉 `modeId`（传 0）。这些都属于 API 签名脆弱性。
- **证据**：`WindowManagerBridge.java:25-31` 的 `findMethod` 只比较 `getParameterTypes().length == argc`；`ShizukuBridge.java:191-195` 只区分 3 参数与 else。
- **修复建议**：用 `Refine`/stub 明确真实签名，`getMethod(name, displayId.class, Mode.class, boolean.class)` 精确匹配；直接传 `d.getSupportedModes()` 得到的 `Display.Mode` 对象，不要重新构造；按 `Build.VERSION.SDK_INT` 分支处理。
- **置信度**：**需真机验证**（SDK 37/OEM 具体签名）。

## 七、置信度标注

### 已确认（静态代码/平台契约/项目文档可直接证明）

P0-1、P0-2、P0-3、P0-4、P1-1、P1-2、P1-3、P1-4、P1-5、P1-7、P1-10、P1-11、P1-12、P1-14、P1-15、P1-16、P2-1、P2-2、P2-3、P2-4、P2-5、P2-6、P2-7、P2-8、P2-9、P2-10、P2-11、P2-13、P2-14。

### 高概率（设备/系统行为依赖，但代码路径和触发条件明确）

P1-6、P1-8、P1-9、P1-13、P1-17、P2-15。

### 需真机验证（Android 17 / HyperOS 4 / Shizuku 版本相关）

P2-12（Shizuku 13.x 具体 API 存活情况）、P2-16（SDK 37 具体方法重载）。

## 八、建议修复顺序

1. **先修 P0-1**（manifest 加 `WRITE_SECURE_SETTINGS` + 真实授权校验），这是所有显示参数的前置条件。
2. **修 P0-4**（MediaProjection `registerCallback` + `onStop` 清理），这是 Android 14+/SDK 37 镜像必现错误。
3. **修 P0-2**（模式切换迁到应用进程的 `DisplayManager.setUserPreferredDisplayMode` + 读回校验），解决“分辨率/刷新率改不了”。
4. **修 P0-3/P1-2/P1-5**（区分逻辑分辨率与物理模式、成功后刷新），修正产品语义与 UI 欺骗。
5. **修 P1-3/P1-4/P1-6**（8 秒回滚状态机改为可持久化、按操作 token 的 watchdog），恢复防砖安全网。
6. **修 P1-9/P1-10/P1-11/P1-12/P1-13**（F3 输入路由：虚拟屏过滤、长按逻辑、后台线程、Shizuku-only 方向判断、uniqueId 兜底）。
7. **修 P1-14/P1-15/P1-8/P1-17/P2-1**（F2 启动、音频路由、镜像配置、hidden API、通知权限）。
8. 最后处理 P2 兼容性/构建/诊断项，并补 `core` 单元测试与真机 G3 验收。

---

**结论摘要**：Lumen 的“分辨率改不了”不是单点问题，而是 **权限（P0-1）+ 模式路径仍用已知失效的 Shizuku shell（P0-2）+ 把逻辑尺寸当物理分辨率（P0-3）+ UI 不刷新（P1-2/P1-5）** 叠加；“能投屏但每次报错”的直接根因是 **P0-4 缺少 MediaProjection.Callback**；“澎湃 4 / Android 17 / SDK 37 不适配”集中在 **MediaProjection/FGS 新契约、hidden API bypass 时机、Shizuku 13.x 私有 API、`am start --display` 旧启动方式、系统音频路由权限** 五类。建议按第八节顺序修复，并在小米平板 6 Pro HyperOS 4 真机上逐项验证。
