# T1 · Shizuku 创建 TRUSTED 非投影虚拟屏（objective 主线）

> 状态：**In Progress · 可行性已验证（2026-12-03 真机 display 15 / canHostTasks=true）**（已获 Lead 批准改 hidden 桩）
> 关联 ADR-0011（显示源）/ADR-0012。参考实现：`reference/android-display-extend/.../job/CreateVirtualDisplay.java`。

## 目标
用 Shizuku（shell uid + hidden API）创建 **TRUSTED、非投影（projection=null）** 的虚拟屏，使其可 `canHostTasks`（承载独立任务/单应用），分辨率/DPI 可调，作为『自建虚拟屏』的系统级正解；MediaProjection 路线保留为无 Shizuku/被拒时的兜底。

## 参考实现要点（已验证于 Android 13/14 同类设备）
- 取服务：`ServiceUtils.getDisplayManager()`（display service binder → `IDisplayManager`）。
- flags = `PUBLIC|SUPPORTS_TOUCH`(+可选 OWN_CONTENT_ONLY|ROTATES_WITH_CONTENT) 且 SDK≥33 追加 `TRUSTED|OWN_DISPLAY_GROUP|ALWAYS_UNLOCKED|TOUCH_FEEDBACK_DISABLED`；SDK≥34 再加 `DEVICE_DISPLAY_GROUP`。
- 调 `IDisplayManager.createVirtualDisplay(VirtualDisplayConfig, IVirtualDisplayCallback, IMediaProjection=null, "com.android.shell")` → displayId。
- `DisplayManagerGlobal.getInstance().createVirtualDisplayWrapper(config, callback, displayId)` 取 `VirtualDisplay`；若 null 抛错。
- 失败( RuntimeException ) 时回退：二次尝试 OWN_CONTENT_ONLY；再失败且无投影 → 用 MediaProjection 创建（现有路线 C）。

## 需要新增的 hidden 桩（从 reference 复制并改包名）
- `lumen/hidden-api-stub/.../android/hardware/display/DisplayManagerGlobal.java`
- `.../IDisplayManager.java`
- `.../IVirtualDisplayCallback.java` / `VirtualDisplayConfig.java` / `VirtualDisplayCallback`（同 reference）
- 目标 SDK 注明 37；改完须附 dumpsys/javap/logcat 证据（AGENTS §4）。

## Write scope
- `lumen/hidden-api-stub/**`（新增桩，**红线：需批准**）
- `lumen/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java`（新增 `createTrustedVirtualDisplay(...)` 与 `getDisplayManagerBinder()`）
- `lumen/app/.../mirror/VirtualDisplayFactory.kt`（新增，Shizuku→兜底 MediaProjection 的封装）
- `lumen/app/.../mirror/MirrorService.kt`（改用 factory，优先 trusted）
- 不改 AIDL 事务号、`gradle/libs.versions.toml`。

## 验证（E4 真机）
- logcat 出现 `virtual display created, displayId=N, uniqueId=virtual:...`；`dumpsys display` 中该 display 为 Virtual 且非 projection 来源。
- 用 Shizuku `IActivityTaskManager.startActivity(setLaunchDisplayId(N))` 把一个 Activity 投到该屏成功（证明 canHostTasks=true）。
- 分辨率/DPI 改变后 `dumpsys display` 反映新尺寸；截图 external 呈现。
- 失败路径：撤销 Shizuku 授权后自动回退 MediaProjection（现有已验收）。

## 里程碑证据（2026-12-03 真机）
- 触发：`adb ... am start -n dev.lumen.screen/.MainActivity --es diag trustedvd` → logcat `LumenDiag: diag[trustedvd] => OK displayId=15 flags=0xbc41`；设备显示数 2→3。
- `dumpsys display`（display 15）：`uniqueId "virtual:com.android.shell,0,lumen-trusted,8"`、`FLAG_TRUSTED`、`FLAG_ALWAYS_UNLOCKED`、**`canHostTasks true`**。
- 结论：Shizuku(com.android.shell) 经 config 版 `createVirtualDisplay` + TRUSTED flags 成功创建**非投影、可承载任务**虚拟屏，**无需 root**。
- 代码：新增 `hidden-api-stub/.../IVirtualDisplayCallback.java`；`ShizukuBridge.createTrustedVirtualDisplay`（反射构造 `VirtualDisplayConfig.Builder` + 4 参 `createVirtualDisplay(config,callback,null,"com.android.shell")`）；`MainActivity` diag 入口。
- 待办：接入 MirrorService（present surface + setDisplayIdToMirror / 在 trusted 屏 launch），失败回退 MediaProjection；WirelessService 亦可改用。
- **任务托管实证（2026-12-03）**：diag `extend` 在 display 17 经 root `am start --display 17 -n com.android.settings/.Settings` 成功；`dumpsys activity activities` 出现 `Display #17`，Settings 任务 #711 `visible=true`、`topResumedActivity=com.android.settings/.Settings$WifiSettingsActivity`。→ trusted 屏真实承载应用任务（扩展模式成立）。

## 端到端可视化扩展（2026-12-03 真机）
- diag `extendview`：在外接屏(display 2)建 `Presentation+SurfaceView`，把 Surface 传给 `createTrustedVirtualDisplay(name,w,h,dpi,surface)` 建 `lumen-extend`（logicalId 19），root `am start --display 19 -n com.android.settings/.Settings`。
- `dumpsys activity activities`：`Display #19` 内 `Task #716 com.android.settings visible=true`。
- 截图（`screencap -d <SurfaceFlinger id>`）：虚拟屏 `lumen-extend`(1280×720) 显示『设置』页；外接 Mi Monitor(2560×1440) 左上 SurfaceView 区域显示同一『设置』内容。
- 文件：builds/lumen_r15_vd.png、builds/lumen_r15_ext.png。
- 结论：**trusted 虚拟屏承载的应用真实呈现在外接显示器，且平板可独立使用**；待优化：SurfaceView 需 scale-to-fill 铺满外接屏（当前 1280×720 居左上、余黑）。

## ExtendService（正式扩展投屏，2026-12-03）
- 新增 `app/src/main/java/dev/lumen/screen/mirror/ExtendService.kt`（`specialUse` 前台服务）：按外接屏**真实分辨率**(实测 2560×1440@360dpi)建 trusted VD → `Presentation` 全屏 `SurfaceView` 填满 → root `am start --display N -n <component>` 托管目标应用；`onDestroy` dismiss + `ShizukuBridge.releaseTrustedVirtualDisplay()`。
- UI 入口：「投屏」页 `扩展投屏（平板独立·示例）` 按钮启动 ExtendService。
- 实测：点击按钮 → `LumenExtend displayId=21 / presentation shown on 2 2560x1440@360dpi`；外接屏**全屏**显示 Settings；`Display #0 topResumed=dev.lumen.screen/.MainActivity`（平板独立），`Display #20/21 topResumed=com.android.settings`。
- 截图：builds/lumen_r16_ext2.png（外接全屏 Settings）、lumen_r16_tab2.png（平板 Lumen）、lumen_r16_ext_uitap.png（UI 点击）。
- **自定义分辨率/DPI（2026-12-03）**：`launchTo` 将 `canvasW/H/Dpi` 作为 extras 传入 ExtendService（0=跟随外接屏=铺满）；ExtendService 用 `getIntExtra` 覆盖。实测 `extcanvas` 传 1920×1080 → `presentation shown on 2 1920x1080@360dpi`（display 25），外接屏左上 1920×1080 区域显示、余黑 → 分辨率可调生效。截图 builds/lumen_r18_ext_canvas.png。
- **释放验证（2026-12-03）**：diag `relgo` 建 trusted VD(display 24) 后调 `ShizukuBridge.releaseTrustedVirtualDisplay()`，显示数 2→2（无残留），说明 `IDisplayManager.releaseVirtualDisplay(callback)` 反射释放有效；「停止扩展投屏」经 stopService→onDestroy 走同一释放路径。
- **应用选择器（2026-12-03 已实现）**：`launchTo` 对物理外接屏改为启动 `ExtendService`（`component=pkg/cls`，启动前 `am force-stop pkg` 保证新建）；「我的→应用投屏」列表点某应用「投屏」即扩展投屏。实测选 `Applist Detector` → `LumenExtend displayId=22`，外接全屏显示该应用；`Display #0=MainActivity`（平板独立）、`Display #22=applistdetector`。截图 builds/lumen_r17_ext_app.png。另增「停止扩展投屏」按钮（stopService→onDestroy 释放 VD）。

## 风险
- HyperOS（Android 17）可能拒绝 shell 建 TRUSTED VD（SecurityException/被拦）→ 若如此，明确记录并保持 MediaProjection 路线；不伪造。
- 修改 hidden-api-stub 属红线改动，**未获 Lead 批准不得动手**。
