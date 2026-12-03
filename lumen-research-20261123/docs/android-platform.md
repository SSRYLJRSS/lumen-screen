# Lumen Android 17 显示平台调研

> 范围：Xiaomi Pad 6 Pro / HyperOS 4.0 / Android 17（API 37），Lumen 的虚拟屏、自定义分辨率/刷新率、外接 HDMI 模式。
> 证据等级：**已确认**＝官方文档或 AOSP 源码；**镜像核对**＝AOSP 17 对应代码经 crDroid 17.0 镜像核对（非 Google 原文）；**【未证实】**＝本机/厂商行为，需真机复核。
> 本机基线（Lead 提供）：display 14「受管理的虚拟显示器」2560×1440@60、owner `com.android.shell`、`canHostTasks=true`；Mi Monitor 4K 最高 30Hz，native 2560×1440@60。

## 0. 结论速览

1. `setForcedDisplaySize` **只改 WindowManager 的逻辑尺寸**（`DisplayInfo.logicalWidth/Height`），不改变 SurfaceFlinger/HWC 的物理显示模式，因此改不了 HDMI/DP 输出分辨率。
2. `setUserPreferredDisplayMode` 只是把「用户偏好」交给 **DisplayModeDirector 投票**；必须命中 `getSupportedModes()`（宽高和刷新率按 float 精确匹配），否则 `userPreferredModeId=INVALID_MODE_ID`，只写入偏好、active mode 不变。本机 HyperOS 4 的 `cmd display ...` 实测正是此现象。
3. Android 14+/17 的 MediaProjection 必须先 `registerCallback()`，且一个 consent token 只能取一次、只能建一个投影；projection-backed VirtualDisplay 在 Android 17 **只能镜像，`canHostTasks=false`**，不能承载桌面/App 任务。
4. 要创建可承载任务的虚拟屏：Shizuku shell uid 调 `IDisplayManager.createVirtualDisplay(config, callback, null, "com.android.shell")`，flags 用 `PUBLIC|OWN_CONTENT_ONLY|TRUSTED|...`；**projection 传 null** 是关键。
5. Android 17 起，targetSdk 37 的应用访问局域网需要 `ACCESS_LOCAL_NETWORK` 运行时权限（NEARBY_DEVICES 组）。
6. HDMI 模式由显示器 EDID + DP Alt Mode 带宽决定，App 只能在已上报模式中选，不能创造 4K@60 等链路不支持的模式。

## 1. `setForcedDisplaySize`：逻辑尺寸 ≠ 物理模式

`IWindowManager.setForcedDisplaySize(int displayId, int width, int height)` 需要 `WRITE_SECURE_SETTINGS`；实现最终落到 `DisplayContent.setForcedSize()`：

```java
// AOSP DisplayContent.java（android-16.0.0_r1 / main 同逻辑）
void setForcedSize(int width, int height, float xDPI, float yDPI) {
    mIsSizeForced = mInitialDisplayWidth != width || mInitialDisplayHeight != height;
    ...
    updateBaseDisplayMetrics(width, height, ...);   // 只改 mBaseDisplayWidth/Height
    reconfigureDisplayLocked();                    // 重新布局，不触碰 Display.Mode
    mWmService.mDisplayWindowSettings.setForcedSize(this, width, height);
}
```

- 它改变的是 `DisplayInfo.logicalWidth/logicalHeight`、应用布局尺寸和 `wm size` 语义；SurfaceFlinger 仍按当前 **物理 mode** 合成，再由 HWC/显示链路缩放到面板。
- 因此 `setForcedDisplaySize(1920,1080)` 不会让 4K 显示器/HDMI 链路切到 1080p，也不会改变 EDID 时序；`Display.getMode()` 返回的仍是旧物理模式（Lumen 审计 P0-3 的根因）。
- 同理 `setForcedDisplayDensityForUser` 只改 density；`freezeDisplayRotation` 只锁旋转。
- 源码：<https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/view/IWindowManager.aidl#L127>；<https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/services/core/java/com/android/server/wm/DisplayContent.java#L3233>

**结论**：自定义分辨率/DPI 的「逻辑覆盖」可以用 `setForcedDisplaySize`/`setForcedDisplayDensityForUser`；但要改 HDMI 物理输出模式，必须走 Display.Mode / `setUserPreferredDisplayMode`（见下节）。

## 2. `Display.Mode` 与 `setUserPreferredDisplayMode`

### 2.1 Display.Mode 构造器（14→17）

Android 17 SDK 37 中 `Display.Mode` 的构造器仍为：

```java
// @hide @TestApi：3 参数，modeId=INVALID_MODE_ID，vsyncRate 默认等于 refreshRate
public Mode(int width, int height, float refreshRate) {
    this(INVALID_MODE_ID, width, height, refreshRate, refreshRate, new float[0], new int[0]);
}
// @UnsupportedAppUsage(maxTargetSdk=R)：4 参数
public Mode(int modeId, int width, int height, float refreshRate) { ... }
// 7 参数：可显式传 vsyncRate 和 alternativeRefreshRates
public Mode(int modeId, int width, int height, float refreshRate, float vsyncRate, ...)
// Android 17 新增 10 参数（parentModeId/sfModeId/ModeFlags），供系统内部模式使用
```

- Android 14/15/16/17 都有 3 参数构造器；Lumen 反射 `getConstructor(int,int,float)` 的写法**正确**，`vsyncRate` 会隐式等于 `refreshRate`，不会丢参数（只有在需要异步 vsync 时才必须用 7 参数版本）。
- 正式 public API 是 `Display.Mode.Builder().setResolution(w,h).setRefreshRate(r).build()`，其 `build()` 内部同样调用 3 参数构造器；所以「3 参数反射」与 public API 等价。
- 源码：<https://github.com/AndroidSDKSources/android-sdk-sources-for-api-level-37.0/blob/master/android/view/Display.java#L2566>、<https://github.com/aosp-mirror/platform_frameworks_base/blob/android-14.0.0_r1/core/java/android/view/Display.java#L2095>

### 2.2 `setUserPreferredDisplayMode` 是偏好，不是命令

Android 17 `IDisplayManager.aidl`：

```java
@EnforcePermission("MODIFY_USER_PREFERRED_DISPLAY_MODE")
void setUserPreferredDisplayMode(int displayId, in Mode mode, boolean storeMode);
@EnforcePermission("MODIFY_USER_PREFERRED_DISPLAY_MODE")
void resetUserPreferredDisplayMode(int displayId);
```

- Android 14–16 是 `setUserPreferredDisplayMode(displayId, mode)` 两参数；Android 17 新增 `storeMode` 三参数；`resetUserPreferredDisplayMode` 也是 17 新增。`MODIFY_USER_PREFERRED_DISPLAY_MODE` 是 `signature` 权限，**Shell 的 `packages/Shell/AndroidManifest.xml` 持有该权限**（AOSP 16/17 Shell 还持有 `ADD_TRUSTED_DISPLAY`/`ADD_ALWAYS_UNLOCKED_DISPLAY`/`ADD_MIRROR_DISPLAY`），所以 Shizuku shell uid 可以调用，普通 App 不行。
- `LocalDisplayAdapter.setUserPreferredDisplayModeLocked()` 会用 `findMode(width,height,refreshRate)` 在 `mSupportedModes` 中精确匹配；匹配成功才得到真实 `mUserPreferredModeId`，失败则 `INVALID_MODE_ID`。
- `DisplayModeDirector.updateUserSettingDisplayPreferredMode()` 只有当 `info.userPreferredModeId` 有效时才添加 `Vote.PRIORITY_USER_SETTING_DISPLAY_PREFERRED_OPTIONS` 投票；投票汇总成 `DesiredDisplayModeSpecs.baseModeId` 后，才由 `LocalDisplayAdapter` 下发给 SurfaceFlinger。`refreshRateOverride` 只是按 UID 的渲染帧率覆盖，不是物理 mode 切换。
- `setBootDisplayMode()` 只设置「下次启动的 boot mode」，不等于立即切 active mode；若 `mIsBootDisplayModeSupported=false` 则只保存偏好。
- 源码：<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/LocalDisplayAdapter.java#L1145>；<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/mode/DisplayModeDirector.java#L1634>；<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/core/java/android/hardware/display/IDisplayManager.aidl#L205>

### 2.3 为什么本机 HyperOS 4 上「偏好写入成功、active 仍 60Hz」

本机实测（Lead 提供）：`cmd display set-user-preferred-display-mode ...` 后 `get-user-preferred-display-mode` 能看到新值，但 `get-active-mode` 仍是 **Mode 4 @ 60Hz**。注意 `cmd display` 自身也是 `new Display.Mode(width, height, refreshRate)`（`DisplayManagerShellCommand.java:680`），与 Lumen 的 3 参数反射完全等价，所以这不是 Lumen 构造器的问题。按 AOSP 17 语义，原因按可能性排序：

1. **请求的 width×height×refresh 没有精确命中 `getSupportedModes()`**（例如 4K@60 不在 Mi Monitor 的 EDID 列表，只有 4K@30；或 60 与面板上报的 59.94/60.0 float bits 不一致）。此时 `mUserPreferredModeId=INVALID_MODE_ID`，DMD 没有用户偏好投票 → active 不变，但 `getUserPreferredDisplayMode()` 仍返回刚写入的 Mode 对象（所以看起来“成功”）。
2. **匹配到了偏好，但底层 `DesiredDisplayModeSpecs`/HWC 不采用**：`mIsBootDisplayModeSupported=false` 时只保存、不立即切换；HyperOS 的 DisplayModeDirector 或 vendor HWC 还可能固定外接屏模式（**【未证实】**，需 dumpsys 核对）。
3. **DisplayModeSpecs 的 `baseModeId` 仍是旧值**：`LocalDisplayAdapter.setDesiredDisplayModeSpecsLocked()` 把 `baseModeId` 转成 SurfaceFlinger `DesiredDisplayModeSpecs` 后异步下发；若 SurfaceFlinger/HWC 拒绝或忽略该 mode（EDID 不支持、DP 链路 bandwidth 不足），active 还是旧 mode。`refreshRateOverride` 只影响渲染帧率，不会让 `Display.getMode()` 变。
4. **设备处于镜像显示组**（`MIRROR_BUILT_IN_DISPLAY` 或 HyperOS 默认镜像）时，外接屏跟随内屏 mode，用户偏好投票被更高优先级策略覆盖（**【未证实】**，可通过 `settings get secure mirror_built_in_display`、`dumpsys display` 核对）。

验证顺序：`cmd display get-supported-modes <id>` → 从列表中原样取 `W H R` 再 `set-user-preferred-display-mode W H R <id> true` → `get-active-mode <id>`；若仍 60Hz，说明不是 App 构造 Mode 的问题，而是该显示器/HyperOS 不接受该偏好。

**可替代方案**：
- 物理 HDMI：只选 `getSupportedModes()` 中的模式；4K@30/2K@60 由 EDID+DP 决定（见 §6）。
- 虚拟屏：`VirtualDisplayConfig.Builder(width,height,dpi)` 可创建任意逻辑尺寸的虚拟屏，再用 `VirtualDisplay.resize()` 改尺寸；刷新率是创建时的 hint，改刷新率通常要重建虚拟屏。
- Root/厂商路径：改 kernel cmdline/DRM mode（`video=HDMI-A-1:...`、`modetest`）或厂商 display service；**不是 App API，需 root + 重启，且可能不被 HWC 支持**。

## 3. MediaProjection（Android 14+/17）

- **registerCallback 是硬性要求**：targetSdk ≥ 34 时，`MediaProjection.createVirtualDisplay()` 前必须调用 `registerCallback(callback, handler)`，否则抛 `IllegalStateException`；`onStop()` 必须释放 VirtualDisplay/Surface 并更新 UI。
- **单 token**：`MediaProjectionManager.getMediaProjection()` 对同一 consent data 只能调用一次；同一 MediaProjection 只能创建一次 VirtualDisplay；token 被停止/复用会抛 `SecurityException`。
- **前台服务**：`getMediaProjection()` 前必须已有 `foregroundServiceType="mediaProjection"` 的前台服务并 `startForeground()`，否则 `MediaProjectionManagerService.start()` 抛 `SecurityException`。Manifest 需 `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PROJECTION`。
- **整屏 vs 单应用**：`MediaProjectionConfig.createConfigForDefaultDisplay()`（API 34+）固定整屏；`createConfigForUserChoice()` 让用户选。Android 17 `MediaProjectionConfig.Builder`（受 `appContentSharing` flag 控制）可 `setSourceEnabled(PROJECTION_SOURCE_DISPLAY, true)` / `setSourceEnabled(PROJECTION_SOURCE_APP, true)` / `setInitiallySelectedSource(...)` / `setAudioRequested(...)`，只保留需要的候选项；flag 关闭时构造 `Builder` 会抛 `UnsupportedOperationException`，需 try/catch 或只用 `createConfigForDefaultDisplay()`。
- **projection-backed 只能镜像**：Android 17 `VirtualDisplayAdapter.shouldOnlyMirror()` 直接 `return mProjection != null;`；`LogicalDisplay.validateCanHostTasksLocked()` 首判 `shouldOnlyMirror() → false`，所以 `canHostTasks=false`，不能启动/承载桌面任务。
- `MediaProjectionManagerService.applyVirtualDisplayFlags()` 还会按类型重写 flags：`TYPE_SCREEN_CAPTURE` 清 `OWN_CONTENT_ONLY`、加 `AUTO_MIRROR|PRESENTATION`；`TYPE_MIRRORING` 清 `PUBLIC|AUTO_MIRROR`、加 `OWN_CONTENT_ONLY|PRESENTATION`；`TYPE_PRESENTATION` 加 `PUBLIC|AUTO_MIRROR|PRESENTATION`。**无论哪种类型，projection!=null 都进入 shouldOnlyMirror 路径**。
- 源码：<https://github.com/AndroidSDKSources/android-sdk-sources-for-api-level-37.0/blob/master/android/media/projection/MediaProjection.java>；<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/VirtualDisplayAdapter.java#L549>；<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/LogicalDisplay.java#L1085>；<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/media/projection/MediaProjectionManagerService.java#L1105>

## 4. VirtualDisplayConfig.Builder + IDisplayManager.createVirtualDisplay

### 4.1 完整签名

```java
// IDisplayManager.aidl（Android 14–17 一致）
int createVirtualDisplay(in VirtualDisplayConfig virtualDisplayConfig,
        in IVirtualDisplayCallback callback,
        in IMediaProjection projectionToken,
        String packageName);
```

`VirtualDisplayConfig.Builder` 的 public 构造器从 Android 14 起是 `Builder(String name, int width, int height, int densityDpi)`；public 方法 `setFlags(int)`、`setSurface(Surface)`、`setRequestedRefreshRate(float)`、`setDisplayCategories(...)`、`build()`。隐藏方法还有 `setUniqueId`、`setDisplayIdToMirror`、`setHomeSupported`（15+）、`setDisplayCutout`/`setIgnoreActivitySizeRestrictions`（16+）等。

`callback` 不能为 null（`DisplayManagerService.createVirtualDisplayInternal` 会抛 `IllegalArgumentException("appToken must not be null")`）；`packageName` 必须与调用 uid 匹配（否则 `SecurityException("packageName must match the owner uid")`）。Shizuku 以 shell uid（2000）调用时必须传 `"com.android.shell"`；AOSP 对 `ROOT_UID` 有 `validatePackageName()` 特例，但 `ownerUid=0`、SELinux/厂商策略常使 trusted display 不可靠，参考实现会在 UserService 里 `Os.setuid(SHELL_UID)` 降到 shell uid。

### 4.2 Shizuku 创建可承载任务的虚拟屏（推荐）

```java
IDisplayManager dm = IDisplayManager.Stub.asInterface(
        new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("display")));
VirtualDisplayConfig config = new VirtualDisplayConfig.Builder(
        "lumen-vd", width, height, dpi)
    .setSurface(surface)                 // 可后置 setSurface
    .setFlags(PUBLIC | OWN_CONTENT_ONLY | SUPPORTS_TOUCH
        | TRUSTED | SHOULD_SHOW_SYSTEM_DECORATIONS
        | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED
        | TOUCH_FEEDBACK_DISABLED | DEVICE_DISPLAY_GROUP) // API 34+
    .build();
IVirtualDisplayCallback callback = new VirtualDisplayCallback(); // IVirtualDisplayCallback.Stub
int displayId = dm.createVirtualDisplay(config, callback, /*projection=*/null,
        "com.android.shell");
VirtualDisplay vd = DisplayManagerGlobal.getInstance()
        .createVirtualDisplayWrapper(config, callback, displayId); // API 34+ 签名
```

- **关键 flags**：`PUBLIC`（系统级可见）、`OWN_CONTENT_ONLY`（不自动镜像、显示自己内容）、`TRUSTED`（系统装饰/输入信任）、`SUPPORTS_TOUCH`、`OWN_DISPLAY_GROUP`/`DEVICE_DISPLAY_GROUP`、`ALWAYS_UNLOCKED`、`TOUCH_FEEDBACK_DISABLED`、`SHOULD_SHOW_SYSTEM_DECORATIONS`。这组 flag 是本机参考实现 `android-display-mirror-main/job/DisplayFlags.auto()` 的原样组合，**projection 必须为 null**。
- **不要加**：`AUTO_MIRROR`（会变镜像语义）、`PRESENTATION`（不必要）、`SECURE`（需 CAPTURE_SECURE_VIDEO_OUTPUT）、`PUBLIC|CAN_SHOW_WITH_INSECURE_KEYGUARD`（服务直接 `IllegalArgumentException`）。
- `TRUSTED` 需要 `ADD_TRUSTED_DISPLAY`；`OWN_DISPLAY_GROUP` 也需要 `ADD_TRUSTED_DISPLAY`；`ALWAYS_UNLOCKED` 需要 `ADD_ALWAYS_UNLOCKED_DISPLAY`。AOSP `packages/Shell/AndroidManifest.xml` 在 Android 16/17 已声明这些权限（platform 签名），所以 shell uid 可用；若 HyperOS 裁剪，会抛 SecurityException（**【未证实】**，用 `dumpsys package com.android.shell` 查）。
- `setRequestedRefreshRate()` 是 hint，不是保证；参考实现故意不设，避免某些面板 SurfaceFlinger 合成相位不匹配导致黑屏。虚拟屏刷新率通常跟 surface/物理屏，需要改刷新率时重建虚拟屏。
- `canHostTasks` 依据：`VirtualDisplayAdapter.shouldOnlyMirror()`（`mProjection != null`）→ `LogicalDisplay.validateCanHostTasksLocked()` 返回 false；projection=null 且 `OWN_CONTENT_ONLY`/`SHOULD_SHOW_SYSTEM_DECORATIONS` → true。源码：<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/VirtualDisplayAdapter.java#L549>、<https://github.com/crdroidandroid/android_frameworks_base/blob/17.0/services/core/java/com/android/server/display/LogicalDisplay.java#L1085>
- Android 17 新增 `VIRTUAL_DISPLAY_FLAG_ALLOWS_CONTENT_MODE_SWITCH = 1<<17`（`@FlaggedApi(FLAG_VIRTUAL_SECONDARY_DISPLAYS)`，需 PUBLIC+TRUSTED，且不能与 AUTO_MIRROR/OWN_CONTENT_ONLY/SHOULD_SHOW_SYSTEM_DECORATIONS 同用），用于让虚拟屏在「扩展/镜像」内容模式间动态切换；普通 Lumen 扩展场景不必启用。

## 5. Android 17 `ACCESS_LOCAL_NETWORK`

Android 17（API 37）新增 `android.permission.ACCESS_LOCAL_NETWORK` **运行时权限**，属于 `NEARBY_DEVICES` 权限组：

- targetSdk 37+：默认屏蔽本地网络；必须在 Manifest 声明 `<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK"/>` 并在运行时请求；否则 TCP/UDP/mDNS/SSDP/NsdManager 等本地流量会被拦截（TCP 通常超时、UDP 常见 EPERM）。
- targetSdk ≤36：系统用 `INTERNET` 权限隐式授予，**不要**在 Manifest 加此权限、也不要在运行时请求。
- 已授予同组其他 NEARBY_DEVICES 权限（如蓝牙）的用户不会再次弹窗；系统选择器（NsdManager `FLAG_SHOW_PICKER`、Google Cast 输出切换器）可跳过广泛权限。
- 官方：<https://developer.android.google.cn/about/versions/17/behavior-changes-17?hl=zh-cn#local-network-protection-permission>、<https://developer.android.google.cn/privacy-and-security/local-network-permission?hl=zh-cn>
- Lumen 若含局域网投屏/发现/WebRTC 本地候选，targetSdk 37 必须加此权限；仅系统显示 API（DisplayManager/IWindowManager）不走本地网络，不受影响。

## 6. 外接 HDMI 模式：EDID/DP 限制

- 外接屏的 `Display.Mode[]` 来自 kernel DRM connector 的 EDID（经 SurfaceFlinger/DisplayDeviceConfig 上报）；`setUserPreferredDisplayMode` 只能在这些 mode 中选，不能创建 EDID 未上报的时序。
- 本机 Mi Monitor：4K 最高 30Hz、native 2560×1440@60。原因是 USB-C DP Alt Mode 的 lane/rate 带宽（以及显示器 EDID 的 detailed timing）限制；4K@60 RGB 8bit 约需 12.5 Gbps，超过该链路可用带宽，所以 EDID 不提供 4K@60 模式。
- `setForcedDisplaySize` 改逻辑尺寸后，SurfaceFlinger/HWC 把逻辑内容缩放到当前物理 mode；`VirtualDisplayConfig` 的任意 width×height 也只决定虚拟屏合成分辨率，最终仍由 HDMI 当前 mode 承载并缩放。
- 要「物理上」出现 4K@60：需要显示器和 DP 链路都支持，并且 EDID 上报；否则只能 root 改 kernel cmdline/DRM custom mode（`video=HDMI-A-1:3840x2160@60`、`modetest`）或改 EDID/固件，**不是 App 能保证的 API**。

## 7. 推荐实现路线

| 路线 | 能力 | 限制 | 适用 |
|---|---|---|---|
| **Shizuku shell + IDisplayManager.createVirtualDisplay(projection=null)** | 创建 PUBLIC/TRUSTED/OWN_CONTENT_ONLY 虚拟屏；可承载任务；可自定义 width/height/dpi | 需 Shizuku/root 降 shell uid；flags 受权限限制；刷新率只是 hint | **Lumen 扩展虚拟屏首选** |
| **root + am start --display / 厂商命令** | 启动 Activity 到指定 display；可改 sysfs/DRM | 需 root；不同 HyperOS 版本路径不同；不能创造 EDID 模式 | 启动 App、调试、厂商兜底 |
| **MediaProjection** | 镜像主屏/单 App 到 Surface（Presentation/SurfaceView） | 必须 FGS + registerCallback + 单 token；projection-backed VD `canHostTasks=false`，**不能承载任务** | 仅「镜像」模式 |
| **物理外接屏直用** | 系统已有 HDMI display，可 `ActivityOptions.setLaunchDisplayId` / `am start --display` | 取决于 HyperOS 是否允许外接屏 host tasks；mode 受 EDID/DP 限制 | 扩展模式优先尝试，无需虚拟屏 |

**落地建议**：
1. 「扩展」：优先直接使用 `DisplayManager.getDisplays()` 里的 `TYPE_EXTERNAL` 物理屏；`getSupportedModes()` 选 mode（4K@30/2K@60），`am start --display <id>` 启动 App；若 HyperOS 阻止外接屏 host task，再走 Shizuku 虚拟屏 + `Presentation`/`SurfaceView` 输出到 HDMI。
2. 「虚拟屏」：Shizuku shell uid + `VirtualDisplayConfig.Builder` + `projection=null` + `PUBLIC|OWN_CONTENT_ONLY|TRUSTED|SUPPORTS_TOUCH|...`；用 `VirtualDisplay.resize()` 改尺寸，刷新率改变时重建。
3. 「镜像」：MediaProjection + `MediaProjectionConfig.createConfigForDefaultDisplay()` + FGS + `registerCallback` before `createVirtualDisplay`；只当作 mirror，不要期待承载 App。
4. 所有 `setUserPreferredDisplayMode`/`createVirtualDisplay` 调用都做 `try/catch SecurityException`，并读回 `Display.getMode()`/`dumpsys display` 校验，失败给明确 UI 提示。

## 8. 真机验证命令清单

```bash
adb shell getprop ro.product.model; adb shell getprop ro.build.version.release
adb shell dumpsys display | grep -E "displayId|canHostTasks|type |supportedModes|userPreferredModeId|mActiveModeId|refreshRateOverride"
adb shell cmd display get-displays
adb shell cmd display get-supported-modes <id>
adb shell cmd display get-active-mode <id>
adb shell cmd display get-user-preferred-display-mode <id>
adb shell cmd display set-user-preferred-display-mode <W> <H> <R> <id> true
adb shell cmd display get-active-mode <id>    # 期望：能命中 supportedModes 才可能变
adb shell dumpsys SurfaceFlinger --display-id
adb shell dumpsys package com.android.shell | grep -E "ADD_TRUSTED|ADD_ALWAYS_UNLOCKED|MODIFY_USER_PREFERRED"
adb shell service list | grep -iE "display|miui|hyper"
adb shell settings get secure mirror_built_in_display
```

- `dumpsys display` 的 `canHostTasks` 来自 `DisplayInfo.toString()`（Android 17 SDK 字段，系统 uid dump 时可见）；`userPreferredModeId`/`supportedModes` 来自 `DisplayDeviceInfo.toString()`。
- 本机已验证：display 14 的 `canHostTasks=true` 与 `owner com.android.shell` 说明「projection=null + trusted/own-content」路线在 HyperOS 4 可行；projection-backed 显示则应为 `canHostTasks=false`。

## 9. 未证实/待复核

- HyperOS 4 对 `MODIFY_USER_PREFERRED_DISPLAY_MODE`、`ADD_TRUSTED_DISPLAY` 的最终授权与 vendor display service 名称/属性：**【未证实】**，需 `dumpsys package com.android.shell` + `service list` 核对。
- HyperOS 是否在 DisplayModeDirector/HWC 层硬锁外接屏 mode：**【未证实】**，需对比 `get-supported-modes` 与 `get-active-mode`、`dumpsys display` 的 `mDisplayModeSpecs`/`refreshRateOverride`。
- Android 17 框架内部代码行号以 crDroid 17.0 镜像为准，Google 原文需在可访问网络环境复核。
