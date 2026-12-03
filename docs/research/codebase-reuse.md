# 有线投屏 App — Extend / Mirror 源码复用地图

> 目标产品功能：①USB 有线投屏到 PC/显示器 + 分辨率/音频可调；②单应用投屏（平板本地另开 App 互不干扰）；③悬浮窗切换键鼠焦点；④虚拟左右双屏共用键鼠。
> 两个上游仓库均为纯 Java（Mirror 含 C/C++ 原生层），基于 **Shizuku + hidden API + AIDL**：
> - `android-display-extend/`（jqssun/android-display-extend）：创建/管理虚拟屏、改分辨率/DPI/方向、绑定输入、悬浮按钮、托管虚拟屏。**它本身不串流**，画面留在本机 Surface 上。
> - `android-display-mirror/`（jqssun/android-display-mirror）：AirPlay / DisplayLink / Moonlight(Sunshine) 串流 + 虚拟屏。**它自带把虚拟屏画面编码成网络流的完整管线**。
>
> 格式：`文件:行号 → 作用 → 新项目怎么复用/改造`。行号基于当前仓库快照。

---

## 一、虚拟屏创建与承载（最核心）

### 1.1 建屏 `job/CreateVirtualDisplay.java`
- `CreateVirtualDisplay.java:34-52` → **入口 `createVirtualDisplay(args, surface)`**：有 Shizuku 权限走 `createByShizuku`（先 ownContentOnly=false，抛异常再 true），再失败退 `createByMediaProjection`。→ 新项目**直接搬整个类**，这就是"造一块能被 App 显示的虚拟屏"的全部逻辑。
- `CreateVirtualDisplay.java:71-109` → **`createByShizuku`**：`IDisplayManager.createVirtualDisplay(config, callback, projection, "com.android.shell")`（SDK34+ 四参重载，`:82-84`）；<34 用十参旧重载 `(callback, projection, packageName, name, w, h, dpi, surface, flags, name)`（`:86-97`）。拿到 `displayId` 后 `getDisplayInfo(displayId).uniqueId`（`:99-101`），再 `DisplayManagerGlobal.getInstance().createVirtualDisplayWrapper(config, callback, displayId)` 包成公开 `VirtualDisplay`（`:102-106`）。→ 复用核心。
- `CreateVirtualDisplay.java:80-81`（关键注释）→ **`projection` 传 null**："projection-backed displays are mirror-only on android 17, can't host tasks"。→ 这是"虚拟屏能否承载/启动 App"的分水岭：**要单应用投屏就必须 projection=null + Shizuku 建 trusted 屏**。
- `CreateVirtualDisplay.java:111-130` → **flags 组装**：基础 `PUBLIC | SUPPORTS_TOUCH`；`ownContentOnly` 时加 `OWN_CONTENT_ONLY`；`rotatesWithContent` 时加 `ROTATES_WITH_CONTENT`；SDK33+ 加 `TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED | TOUCH_FEEDBACK_DISABLED`；SDK34+ 再 `DEVICE_DISPLAY_GROUP (1<<15)`。→ 单应用投屏用 `OWN_CONTENT_ONLY`；双屏隔离用 `OWN_DISPLAY_GROUP`；焦点隔离需自己补 `OWN_FOCUS (1<<14)`（见 Mirror `DisplayFlags.java:31`）。
- `CreateVirtualDisplay.java:132-141` → `IVirtualDisplayCallback.Stub` 空实现（onPaused/onResumed/onStopped）。→ 必须提供的桩，直接照抄。
- `CreateVirtualDisplay.java:144-158` → `VirtualDisplayConfig.Builder(name,w,h,dpi).setSurface(surface).setFlags(flags)`；SDK34+ `setRequestedRefreshRate(refreshRate)`。→ 分辨率/刷新率从这里进。

### 1.2 参数 `job/VirtualDisplayArgs.java`
- `VirtualDisplayArgs.java:6-43` → Parcelable：`name/width/height/refreshRate/dpi/rotatesWithContent`，0 值兜底 `1920x1080@60/160`。→ **直接搬**，作为跨 Activity 传参载体（`ManagedVirtualDisplayActivity` 从 Intent 取）。

### 1.3 托管承载 `job/PresentManagedVirtualDisplay.java` + `ManagedVirtualDisplayActivity.java`
- `PresentManagedVirtualDisplay.java:31-50` → **`start()`**：获取 Shizuku → 请求 MediaProjection → 用 `ActivityOptions.makeBasic().setLaunchDisplayId(hostDisplay.getDisplayId())` 把 `ManagedVirtualDisplayActivity` 启到 **host display 上**。→ "hosted 虚拟屏=在一个显示上用 Activity 承载另一块虚拟屏"的范式，双屏合成可借鉴。
- `PresentManagedVirtualDisplay.java:38-40` → `DisplayHidden.getType()==3 (TYPE_WIFI)` 判断 WiFi display 免投影。→ 有线/HDMI 判断可参考 Display type。
- `PresentManagedVirtualDisplay.java:52-92` → MediaProjection 授权流程；Android 14+ 用 `MediaProjectionConfig.createConfigForDefaultDisplay()`。→ 需要"投本机整个屏幕"时复用。
- `ManagedVirtualDisplayActivity.java:104-144` → SurfaceView 的 `surfaceCreated` 回调里调 `CreateVirtualDisplay.createVirtualDisplay(args, surface)` 写入 `State.managedVirtualDisplay`；`surfaceDestroyed` 时换成 `ImageReader.newInstance(w,h,RGBA_8888,2).getSurface()` **保活**（`:137-142`）。→ **"显示端断开但虚拟屏不销毁"的关键技巧**，无 PC 客户端时用 ImageReader 占位。
- `ManagedVirtualDisplayActivity.java:146-177` → **触摸回灌**：把本地触摸坐标按 rotation/缩放 `_adjustTouchCoordinates` 换算，`MotionEventHidden.setDisplayId(displayId)`，再 `ServiceUtils.getInputManager().injectInputEvent(event,0)`。→ 复用为"PC 端鼠标事件回灌到虚拟屏"（配合 Mirror 的 SunshineMouse）。
- `ManagedVirtualDisplayActivity.java:125-129` → 创建后 `navigateToDisplayDetail(displayId)`。→ 建屏后跳详情页的 UX 参考。

---

## 二、显示参数：分辨率 / DPI / 方向 / 模式

### 2.1 显示模式 `job/ApplyDisplayMode.java` + `shizuku/ServiceUtils.java`
- `ApplyDisplayMode.java:18-25` → `ServiceUtils.setUserPreferredDisplayMode(displayId, mode, false)`，随后 `State.resumeJobLater(750)` 等系统生效。
- `ServiceUtils.java:289-347` → **反射解析 hidden `IDisplayManager.setUserPreferredDisplayMode`**；`:300-312` 遍历 `dm.getClass().getMethods()` 找方法（**因为 hidden-api-stub 故意不声明该 API**，见 `hidden-api-stub/.../IDisplayManager.java:18` 注释）；`:313-329` 兼容 2 参/3 参签名 `invoke`。
- `ServiceUtils.java:331-347` → 用反射构造 `Display.Mode(physicalW, physicalH, refreshRate)`（`:380-386`），只传宽高刷新率让显示栈去解析具体硬件模式。→ **改刷新率/分辨率的高级方案**，比 setForcedDisplaySize 更"正规"。

### 2.2 强制分辨率 `job/ChangeResolution.java`
- `ChangeResolution.java:42-47` → `wm.getBaseDisplaySize(displayId, baseSize)` 存旧值 → `wm.setForcedDisplaySize(displayId, width, height)`。
- `ChangeResolution.java:48-116` → **8 秒确认对话框 + 超时回滚**机制（`CONFIRM_TIMEOUT_SECONDS=8`，未确认则 `setForcedDisplaySize(displayId, oldWidth, oldHeight)`，`:112-116`）。→ **防砖必备**，改分辨率必搬。

### 2.3 强制 DPI `job/ChangeDPI.java`
- `ChangeDPI.java:38-39` → `wm.setForcedDisplayDensityForUser(displayId, dpi, 0)`；`:104-109` 未确认回滚 `setForcedDisplayDensityForUser(displayId, oldDpi, 0)`。→ 搬。

### 2.4 方向 `job/ChangeRotation.java`
- `ChangeRotation.java:25-70` → `rotation==-1`(自由)：`setIgnoreOrientationRequest(false)` + `setFixedToUserRotation(0)` + `thawDisplayRotation(displayId,"WindowManagerShellCommand#free")`；否则(锁定)：`setIgnoreOrientationRequest(true)` + `setFixedToUserRotation(2)` + `freezeDisplayRotation(displayId, rotation, "...#lock")`。两处都带 `catch(Error)→无 caller 重载` 的兜底（`:40-47`、`:62-69`）。→ 复用；双屏左右布局时锁死方向用这段。

### 2.5 复位 `job/ResetDisplayConfig.java`
- `ResetDisplayConfig.java:21-59` → 依次 `clearForcedDisplaySize` / `clearForcedDisplayDensityForUser(displayId,0)` / `resetUserPreferredDisplayMode` / `setIgnoreOrientationRequest(false)` / `setFixedToUserRotation(0)` / `thawDisplayRotation`。→ 退出清理用，**每个 try-catch 独立**避免一处失败全崩，照搬。

### 2.6 hidden API 签名清单（`hidden-api-stub/src/main/java/`）
- `android/view/IWindowManager.java:15-41`：`getBaseDisplaySize / getInitialDisplaySize / setForcedDisplaySize / setForcedDisplayDensityForUser / clearForcedDisplaySize / clearForcedDisplayDensityForUser / freezeDisplayRotation(2 重载) / thawDisplayRotation(2 重载) / setFixedToUserRotation / setIgnoreOrientationRequest`。
- `android/hardware/input/IInputManager.java:16-34`：`getInputDevice / getInputDeviceIds / injectInputEvent / addPortAssociation / removePortAssociation / addUniqueIdAssociation / removeUniqueIdAssociation / addUniqueIdAssociationByPort / addUniqueIdAssociationByDescriptor / removeUniqueIdAssociationByDescriptor`。
- `android/hardware/display/IDisplayManager.java:28-36`：`getDisplayInfo / createVirtualDisplay(2 重载)`（`setUserPreferredDisplayMode` 故意不声明，走反射）。
- `android/media/IAudioService.java`、`android/app/IActivityTaskManager.java`、`android/view/DisplayAddress.java`、`android/view/DisplayInfo.java`、`android/media/AudioDeviceAttributes.java` 等。→ **新项目整目录 `hidden-api-stub` 直接拷走**，这是全部 hidden API 的类型桩。

---

## 三、输入设备 → 显示 绑定（IInputManager）

- `job/BindInputToDisplay.java:19-31` → 取 `InputRouting.getInputDeviceDescriptorToPortMap()` 与目标 `DisplayInfo`，调 `InputRouting.bindInputToDisplay(...)`。
- `job/InputRouting.java:44-103` → **核心绑定**：只处理外接设备（`PlatformCompat.isExternalInputDevice`）；现代路径 `removeUniqueIdAssociationByDescriptor(desc)` + `addUniqueIdAssociationByDescriptor(desc, String.valueOf(displayInfo.uniqueId))`（`:54-56`）；不支持则退化到 `inputPort`：`remove/addUniqueIdAssociation(port, uniqueId)`（`:65-66`）；再退化到 port 级：`removePortAssociation(port)` + `addPortAssociation(port, ((DisplayAddress.Physical)displayInfo.address).getPort())`（`:76-78`）。**三级退化**。
- `job/InputRouting.java:18-42` → `getInputDeviceDescriptorToPortMap()`：调 `State.userService.dumpInput()`（UserService 里 `dumpsys input`）解析 `Descriptor:`→`Location:` 生成 descriptor→port 映射。→ 依赖 Shizuku UserService 跑 shell 命令。
- `job/InputRouting.java:105-115` → `bindAllExternalInputToDisplay(displayId)` 遍历所有设备绑定。→ 一键把当前所有外接键鼠绑到某屏。
- `job/InputRouting.java:122-159` → `restoreExternalInputToDefault()` **安全网**：把外接设备解绑回默认屏，防止蓝牙鼠标被绑到不可见屏导致"指针消失"。→ 必搬。
- `job/BindAllExternalInputToDisplay.java:12-18` → Job 包装。
- `job/InputDeviceMonitor.java:15-55` → `registerInputDeviceListener`；`onInputDeviceAdded` 时若 `State.lastSingleAppDisplay>0` 自动对新设备 `BindInputToDisplay`。→ **热插拔自动绑定**，单应用投屏场景直接复用。
- 事件注入范式：`ManagedVirtualDisplayActivity.java:168-171`（`MotionEventHidden.setDisplayId` + `injectInputEvent`）；Mirror `SunshineMouse.java` 同法（PC 鼠标→目标屏）。

---

## 四、悬浮按钮（TYPE_APPLICATION_OVERLAY）—— 可扩展成"键鼠焦点切换"

- `job/StartFloatingButton.java:18-26` → Job：`startService(FloatingButtonService)` 带 `display_id`。
- `FloatingButtonService.java:37-83` → `startFloating(context, displayId, dryRun)`：先查 `Settings.canDrawOverlays`；有 Shizuku 直接起 Service，无 Shizuku 退 `TouchpadAccessibilityService`（无障碍方案）。
- `FloatingButtonService.java:115-161` → **建悬浮窗**：`LayoutParams(WRAP, WRAP, TYPE_APPLICATION_OVERLAY, FLAG_NOT_FOCUSABLE, TRANSLUCENT)`；**关键 `createDisplayContext(display)` 让 WindowManager 挂到指定 display**（`:152-153`）；`addView`。
- `FloatingButtonService.java:163-202` → 拖动移动、单击 `TouchpadActivity.performBackGesture`（注入返回手势）、双击 `launchLastPackage`。→ **改造点：把单击/长按改成"切换键鼠焦点"**——即调 `InputRouting.bindInputToDisplay` 把外接键鼠在 display A/B 间迁移（见 ③）。
- `FloatingButtonService.java:207-225` → 5 秒淡出、触摸复位。

---

## 五、Shizuku / UserService / hidden API 范式

- `shizuku/ShizukuUtils.java:7-22` → `Shizuku.checkSelfPermission()` 判权限，`hasShizukuStarted()` 试取 UID 判断服务存活。
- `shizuku/ServiceUtils.java:51-85` → **总入口 `initWithShizuku()`**：用 `new ShizukuBinderWrapper(SystemServiceHelper.getSystemService(名))` + `I*.Stub.asInterface(...)` 拿全套系统 AIDL：`IActivityTaskManager("activity_task")`、`IActivityManager`、`IWindowManager`、`IDisplayManager`、`IInputManager`、`IPermissionManager("permissionmgr")`、`IPackageManager("package")`、`IAudioService`。→ **新项目直接搬这个类，是所有 hidden API 调用的基座**。
- `ServiceUtils.java:104-141` → `startActivity(intent, options)` 用 `IActivityManager.startActivityAsUserWithFeature(..., "com.android.shell", ...)` 以 shell 身份启动。
- `ServiceUtils.java:143-247` → `launchPackage(context, pkg, targetDisplayId)` / `launchAppWithShizuku`：`ActivityOptions.setLaunchDisplayId(targetDisplayId)` + `ActivityOptionsHidden.setLaunchWindowingMode(FULLSCREEN)`；失败则 `InputRouting.restoreExternalInputToDefault()`（`:223-241`）。→ **单应用投屏的启动实现**（②直接复用）。
- `ServiceUtils.java:395-421` → 各服务 getter 懒初始化。
- `shizuku/UserService.java:15-190` → `IUserService.Stub`（跑在 Shizuku 的 shell 进程）：`dumpInput()`=`dumpsys input`（`:63-66`）、`fetchLogs()`=`logcat -d`、`setScreenPower()`（`:90-134`，SDK35 用 `IDisplayManager.requestDisplayPower`，否则 SurfaceControl）、`startListenVolumeKey()`=`getevent` 监听音量键（`:136-177`）。→ 需要 root 级 shell 命令时复用。
- `State.java:91-98` → `Shizuku.UserServiceArgs(...).daemon(true).processNameSuffix("extend")` 绑定守护进程。
- `shizuku/SurfaceControl.java:22-196` → **反射 `android.view.SurfaceControl`**（scrcpy 同款）：`createDisplay / setDisplaySurface / setDisplayProjection / setDisplayLayerStack / getBuiltInDisplay / getPhysicalDisplayToken / getPhysicalDisplayIds / setDisplayPowerMode / destroyDisplay`；`:91-127` 兼容 Android 10 前后 `getBuiltInDisplay`/`getInternalDisplayToken` 改名。→ 关屏/点屏、底层显示控制复用。
- Job/状态机范式：`job/Job.java`（接口 `void start() throws YieldException`）、`AcquireShizuku.java:12-29`（异步授权 yield）、`State.java:100-150`（`startNewJob/resumeJob/resumeJobLater`，遇到 YieldException 保存 currentJob 待恢复）。→ **"异步授权/弹窗后继续"的调度框架，跨 Activity 复用**。

---

## 六、Mirror 侧：虚拟屏画面 → 编码成流

### 6.1 端到端链路
链路：`OverviewFragment → SunshineFragment → SunshineHost.start()`（起 JmDNS `_nvstream._tcp`@47989 + `SunshineServer.start()`）→ 原生 `libsunshine`（Sunshine v2025.122，Moonlight 协议）→ 回调 `SunshineServer.createVirtualDisplay(session,w,h,fps,packetDuration, Surface, shouldMute)` → `ProjectViaSunshine` → `StreamRenderer`（GL）→ 把虚拟屏输出渲染进 **MediaCodec 的输入 Surface** → 原生编码/网络发送（moonlight-common-c）。

### 6.2 关键文件
- `sunshine/SunshineHost.java:32-87` → 起服务：写证书、JmDNS 注册 `_nvstream._tcp.local.`@47989、`SunshineServer.start()`；`:159-212` 用 BouncyCastle 生成自签 `cacert.pem/cakey.pem`。→ **局域网发现 + TLS 证书生成**直接复用（有线不需要 JmDNS，改 USB 传输即可）。
- `sunshine/SunshineServer.java:15-19` → `System.loadLibrary("sunshine")` + `native start()/setSunshineName/setPkeyPath/setCertPath/setFileStatePath/submitPin`。→ 原生入口。
- `sunshine/SunshineServer.java:57-80` → 原生回调 `createVirtualDisplay(...)`：`surface` 是 **MediaCodec 创建的输入 Surface**，据此 `SunshineMouse/Keyboard/Gamepad.initialize` + `new ProjectViaSunshine(...)`。→ **"编码器 Surface 作为虚拟屏输出目标"的接线点**。
- `sunshine/ProjectViaSunshine.java:42-91` → 若镜像模式复用共享 `SunshineState.pipeline`（多客户端 `addOutput`）；否则 `CreateVirtualDisplay.createForStream(args, surface)` 直接建屏。→ 多会话/多屏输出范式。
- `job/StreamRenderer.java:28-478` → **GL 共享管线核心**：EGL+GLES2，把虚拟屏的输入 Surface（`SurfaceTexture` + `GL_TEXTURE_EXTERNAL_OES`）每帧 `updateTexImage`，再 `eglSwapBuffers` 到**一个或多个 encoder 输出 Surface**（`:438-477`）。`:139-180` `addOutput/removeOutput` 支持多客户端；`:216-298` `_setup` 建 EGL、portrait/landscape 双 SurfaceTexture + FBO；`:314-320` 按比例加黑边 viewport。→ **④左右双屏共享一套渲染/多 PC 客户端的核心**，几乎可原样搬。
- `job/CreateVirtualDisplay.java`（Mirror）`:60-91` `createForStream`：Shizuku trusted 优先，否则 MediaProjection；`:105-119` **自定义 flag 被拒→自动 flag 重试**；`:230-252` `changeAspectRatio` 用 `setForcedDisplaySize(DEFAULT_DISPLAY, ...)` 让内部屏比例匹配投屏。→ 补了 extend 没有的"流场景建屏+比例匹配"。
- `job/DisplayFlags.java:28-140` → 全量 flag 常量（含 `OWN_FOCUS 1<<14`、`STEAL_TOP_FOCUS_DISABLED 1<<16`）、`auto()`、`current()`、`CONFLICTS={{PUBLIC,CAN_SHOW_WITH_INSECURE_KEYGUARD}}`。→ ②③的焦点/分组 flag 参考。
- `job/CaptureAudio.java:1-60`+ → **音频双通道**：`REMOTE_SUBMIX`（需 `CAPTURE_AUDIO_OUTPUT`，在 Shizuku 进程录整机输出、会静音本地）vs `AudioPlaybackCapture`（需 MediaProjection+RECORD_AUDIO，本地不静音，但 ALLOW_CAPTURE_BY_NONE 的 App 录不到）；sink 各自 PCM 格式（Moonlight 48kHz float→Opus / AirPlay 44.1kHz S16LE）。→ **①"音频可调"直接复用**。
- 原生编码：`app/src/main/cpp/sunshine.cpp`（`MediaCodec`/`AMediaCodec`）、`video.cpp`（编码器探测 H.264/HEVC/AV1、YUV444）、`stream.cpp/rtsp.cpp/nvhttp.cpp`（Moonlight 协议）、`dependencies/` 内置 `moonlight-common-c`、`opus`、`openssl-cmake`、`Simple-Web-Server`。→ PC 端用现成 **Moonlight 客户端**即可接收（①的 PC 客户端现成方案）。
- 输入回流：`sunshine/SunshineMouse.java:1-80`+（`IInputManager.injectInputEvent` + `MotionEventHidden.setDisplayId`，按 client 几何映射坐标）、`SunshineKeyboard/Gamepad`、`SunshineCursorOverlay`（PC 光标绘制）。→ ③④"PC 键鼠控制平板"复用。
- 跨 App 集成：`MirrorTouchscreenProvider.java` + `MirrorTouchscreenBridge`（ContentProvider 暴露可触摸 display 列表，需 `INTERACT_ACROSS_USERS_FULL`）；extend 侧 `MirrorIntegrationHelper.java:11-94` 已用 intent action + `content://...displaymirror.touchscreen/displays` 协作。→ **两 App 分模块协作的现成范式**，新项目可"投屏引擎 App + 控制 App"拆包。
- 显示链路其它方案（可参考/替代）：`displaylink/ProjectViaDisplaylink.java`（USB DisplayLink 硬件）、`airplay/AirPlayService.java`+`doubletake/`（Go 实现的 AirPlay1/2 接收端）。→ ①若走 USB DisplayLink 芯片可看 `displaylink/`。

---

## 七、构建要素

| 项 | android-display-extend | android-display-mirror |
|---|---|---|
| Gradle wrapper | **9.8.1** | **9.8.1** |
| AGP | 9.4.1（`gradle/libs.versions.toml`） | 9.4.1 |
| compileSdk / target | **37** / 37 | 37 / 37 |
| minSdk | **26** | 26 |
| Java | 11（当前 JDK 21 可编） | 11 |
| NDK | 无（纯 Java） | **27.0.12077973** + CMake 4.1.2 |
| hidden API | `compileOnly project(':hidden-api-stub')` + `dev.rikka.tools.refine` 4.1.0 + `Refine.unsafeCast` | 同 |
| Shizuku | `dev.rikka.shizuku:api:13.1.5` + `provider:13.1.5` | 同 |
| 其它依赖 | `hiddenapibypass:6.1`、`refine:runtime:4.4.0`、material/navigation/recyclerview/lifecycle | 另加 `libsu:6.0.0`、`bcpkix-jdk18on:1.83`、`jmdns:3.6.3`、`fileTree(app/libs *.aar)` |
| 签名 | `local.properties`：`storeFile=F:\vibecode\touping\.keystore\release.keystore`，`storePassword/keyPassword=displayextend`，`keyAlias=displayextend`；无 local.properties 时 release 不签名 | `local.properties` **为空**（缺 `sdk.dir` 与 storeFile） |
| 能否本地 `assembleDebug` | **可以**：SDK 已装、`app/build/outputs/{apk,bundle}` 有历史产物、依赖已缓存；纯 Java 无 NDK | **大概率不行（需补料）**：`app/libs` 与 `jniLibs` 均为空（缺 DisplayLink/doubletake gomobile AAR），`local.properties` 缺 `sdk.dir`；且要从源码编 OpenSSL/Opus/moonlight + NDK27/CMake4.1.2。根目录已有构建好的 `android-display-mirror-zh-release.apk` 可作参考 |

- hidden-api-stub 机制：**手写 `android.*` 同名 hidden 类的空桩**（`IWindowManager/IDisplayManager/IInputManager/IAudioService/IPackageManager/IActivityTaskManager/SurfaceControl/DisplayAddress/DisplayInfo/...`）+ AIDL 自动生成（`hidden-api-stub/build/generated/...`），主模块 `compileOnly` 只用于编译期类型，运行时由 `Refine.unsafeCast` 转真实系统对象。→ 新项目整模块拷走。
- 原生层（Mirror）`app/src/main/cpp/CMakeLists.txt`：`add_library(sunshine SHARED ...)` 汇总 `sunshine.cpp/stream.cpp/rtsp.cpp/nvhttp.cpp/audio.cpp/video.cpp`，并 `add_subdirectory` 引入 `moonlight-common-c/enet`、`openssl-cmake(3.5.5)`、`opus`、`Simple-Web-Server`。→ 若要自建编码传输，这条原生管线是最大工程量。

---

## 八、差距清单（为满足 ①–④ 还缺什么）

### ① USB 有线投屏到 PC/显示器 + 分辨率/音频可调
- **缺 USB 传输通道**：两仓库全部走 WiFi（Sunshine/Moonlight 走网、AirPlay 走网、DisplayLink 走 USB 芯片但属硬件方案）。"USB 有线"需新增 **AOA / USB tethering / adb forward 的 socket 传输** + scrcpy 式 framing（H.264 裸流 + 控制通道），或直接用 DisplayLink USB 硬件路径（`displaylink/`）。
- **缺 PC/显示器客户端**：Sunshine+Moonlight 的 PC 客户端现成（可先落地）；但"显示器直连"需 HDMI sink 设备（如 Android TV 棒/树莓派跑客户端）。
- 分辨率可调：复用 `setForcedDisplaySize` / `VirtualDisplayConfig`（已有）。
- 音频可调：复用 `job/CaptureAudio.java` 双通道 + Opus（已有）。

### ② 单应用投屏（平板本地另开 App 互不干扰）
- 已有：`CreateVirtualDisplay` + `OWN_CONTENT_ONLY` + `ServiceUtils.launchPackage(targetDisplayId)`（单 App 启动到虚拟屏）。
- **缺**：Android 无公开"把某个已运行 App 单独投到某 display"的 API；只能"在目标 display 上重新启动该 App 的 Activity"（`setLaunchDisplayId`）或 Shizuku 强制。需明确"单应用=在虚拟屏上启动该 App 实例"。
- **缺焦点/输入隔离**：需 `OWN_FOCUS (1<<14)` + 独立 `OWN_DISPLAY_GROUP`，并保证本机操作 App 不被虚拟屏抢焦点（`DisplayFlags.java:31` 有常量，但 extend 未组合使用）。

### ③ 悬浮窗切换键鼠焦点
- 已有：`FloatingButtonService`（`TYPE_APPLICATION_OVERLAY` + `createDisplayContext`）；`InputRouting.bindInputToDisplay` 可把外接键鼠绑到任一 display。
- **缺切换策略**：需一个"焦点目标 display 列表 + 当前焦点"状态机；切换时对每个外接设备 `removeUniqueIdAssociationByDescriptor` 再 `addUniqueIdAssociationByDescriptor(新 display.uniqueId)`（**先解绑再绑，避免多绑冲突**）。
- **缺按设备组路由**：现 `InputRouting` 是按 descriptor/port **全局**绑到某 display，不能"键盘去 A 屏、鼠标留 B 屏"；多屏共用键鼠需做设备分组。

### ④ 虚拟左右双屏共用键鼠
- 已有：可建两块 `PUBLIC|OWN_CONTENT_ONLY|OWN_DISPLAY_GROUP` 虚拟屏（各自 displayId）；`StreamRenderer.addOutput` 支持一屏多输出/多客户端；外部键鼠按焦点 display 路由。
- **缺 PC 端左右屏合成/布局**：两块虚拟屏在 PC 上并排显示需客户端合成两路流（或两路 Moonlight 会话）。
- **缺双屏坐标/焦点协调**：跨屏鼠标移动（移到 A 屏边缘切到 B 屏）、两屏 DPI/分辨率协调、`OWN_DISPLAY_GROUP` 分组与 `STEAL_TOP_FOCUS_DISABLED` 组合。

---

## 九、结论：最可复用的 5 个模块 + 最大 3 个缺口

**最可复用（几乎可直接搬）**
1. **`extend .../job/CreateVirtualDisplay.java` + `VirtualDisplayArgs.java`** — Shizuku hidden API 建虚拟屏（flags/刷新率/own-content），含 projection 回退。
2. **`extend .../shizuku/ServiceUtils.java` + 整个 `hidden-api-stub/` + `SurfaceControl.java`** — hidden API 获取与反射调用基座（IDisplayManager/IWindowManager/IInputManager/IAudioService…）。
3. **`extend .../job/InputRouting.java` + `BindInputToDisplay.java` + `InputDeviceMonitor.java`** — IInputManager 输入设备→display 三级绑定 + 热插拔自动绑定 + 安全回默认。
4. **`extend .../FloatingButtonService.java`** — `TYPE_APPLICATION_OVERLAY` + `createDisplayContext(display)` 悬浮窗，天然适合改造成"键鼠焦点切换"。
5. **`mirror .../job/StreamRenderer.java` + `CreateVirtualDisplay.createForStream()` + `job/CaptureAudio.java`** — 虚拟屏画面 → GL → MediaCodec/网络编码的多输出管线（含端口音频双通道），是"把虚拟屏送去 PC"的现成引擎（PC 端可用 Moonlight）。

**最大 3 个缺口**
1. **USB 有线传输 + PC/显示器接收端**：两仓库都是 WiFi 串流；需 scrcpy 式/AOA/USB-tethering 传输与接收客户端（Sunshine 的 PC/Moonlight 客户端可先顶上 WiFi 场景）。
2. **单应用投屏的 displayId 启动与焦点隔离**：需 `OWN_CONTENT_ONLY` 建屏 + 在目标 display 启动 App（`setLaunchDisplayId`）+ `OWN_FOCUS`/`OWN_DISPLAY_GROUP` 保证本机互不干扰。
3. **跨显示键鼠焦点切换 + 双屏合成布局**：`InputRouting` 需从"全局绑定"升级为"按设备组/按焦点路由"，PC 端需左右双屏合成与跨屏坐标切换。
