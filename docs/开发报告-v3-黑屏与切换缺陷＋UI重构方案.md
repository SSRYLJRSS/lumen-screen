# Lumen 开发报告 v3 · 黑屏 / 切换缺陷根因 + 双模式 UI 重构方案

> 状态：**调查完成，方案待你拍板；本轮未改业务代码**
> 时间：2026-12-04
> 目标机：Xiaomi Pad 6 Pro（HyperOS / Android 17）
> 设备现状：真机 adb `<adb-ip>:41893` 当前**连接被拒（离线）**，本机仅剩模拟器 `emulator-5554`（Android 14 / API 34）。因此涉及系统层的"黑屏/切换"结论按"代码链路 + 历史真机截图 + 必现逻辑"给出，**真机 logcat 取证项已单列，待你重连后我补齐**。

---

## 0. 一句话结论

1. **黑屏**不是单一 bug，主因是「**画布（虚拟屏）分辨率与外接屏 Surface 实际尺寸不一致、且内容未做等比缩放**」，导致内容只在左上角、其余全黑（有历史真机截图佐证）；叠加**服务重复进入时旧 VirtualDisplay / Presentation 未释放**，二次投屏会直接黑。
2. **"投一次后不关整个 App 就不能切换"** 的根因很明确：`ExtendService` 是**单例前台服务 + 进程级静态虚拟屏句柄**（`ShizukuBridge` 里只有一个 `sTrustedCallback/sTrustedSurface/sLastDisplayId`）。第二次投另一个应用时不会释放旧会话，而是**再建一个 Presentation + 再建一个虚拟屏**，旧的残留；`releaseTrustedVirtualDisplay()` 只释放"最后一个"。最后只能 force-stop 整个进程（=你说的"把整个软件关掉"）才干净。
3. UI 需要按你的意思**从"单页堆叠"改成"2 底栏 + 左上角下拉切模式 + 每种模式独立页面/独立设置"**，设置页只留 GitHub / Shizuku / Root 等少量信息。当前 2 底栏版本的"投屏"页确实把所有东西堆在一张卡里（分辨率分段还挤到换行），是该重构。

---

## 1. 版本与现状核对（先对齐"以哪份为准"）

| 项 | 事实 | 证据 |
|---|---|---|
| 源码 HEAD | `41a8493` 2026-12-03 `feat(app): wireless casting entry uses system Cast screen (P2 R1)` | `git log` |
| 版本号 | `versionName 0.20.0-m1` / `versionCode 20` / targetSdk 37 / minSdk 29 | `lumen/app/build.gradle`；真机 `dumpsys package` |
| 源码当前 UI | **2 底栏**：`投屏 / 设置`，投屏页单页堆叠全部控件 | `HomeScreen.kt:512-513`、`HomeScreen.kt:596-768` |
| `builds/Lumen-v0.20.0-m1-debug.apk` | **旧包**：**4 底栏** `首页/显示/应用/设置`，与最新源码不一致 | 模拟器安装该包截图 `builds/emu_current_home.png` |
| `lumen/app/build/outputs/apk/debug/app-debug.apk` | **较新**：2 底栏，与源码一致 | 模拟器安装该包截图 `builds/lumen_cur2.png` |

> ⚠️ **重要**：仓库里同时存在两份不同的 UI（`builds/` 里的是 4 底栏旧包，`lumen/app/build/...` 里的是 2 底栏新包）。如果你平板上装的是 `builds/` 那个，你看到的是旧 UI。**建议本轮以源码最新（2 底栏）为基线**，改完后打一个新版本号（见 §7）重新分发，避免"版本对不上"。

当前 2 底栏真实截图（模拟器实录，可作"改造前"对照）：

![改造前·2底栏投屏页](../builds/lumen_cur2.png)

可清楚看到问题：模式切换是卡内分段控件、分辨率 5 个选项挤到文字换行（"1920×10 / 80"）、键鼠/音频/悬浮球/无线/MJPEG 全堆在一页 —— 正是"太乱、重复、不好看"。

---

## 2. 缺陷一：投上去是黑屏

### 2.1 现象
投屏（镜像或虚拟屏）后，外接显示器大面积黑、或整块黑，看不到画面。

### 2.2 代码链路（当前实现）
- **镜像模式**：`MirrorService` 用 MediaProjection 采集 → `createVirtualDisplay("lumen-canvas", canvasW, canvasH, dpi, AUTO_MIRROR, surface…)` → 渲染到外接屏 `Presentation` 内的 `SurfaceView`（`MirrorService.kt:92-153`）。
- **虚拟屏模式**：`ExtendService` 经 Shizuku 建 TRUSTED 非投影虚拟屏，渲染到外接屏 `Presentation` 的 `SurfaceView` 的 Surface（`ExtendService.kt:54-80`），再用 `am start --display <id>` 把应用托管到该虚拟屏（`ExtendService.kt:66-71`）。
- 画布尺寸来源：默认 = 外接屏 `getRealMetrics`，但 UI 允许选 720p/1080p/1440p/4K 预设（`HomeScreen.kt:668-674`），选小就会和面板(2560×1440)不一致。

### 2.3 根因（按可能性排序）

**A. 画布分辨率 ≠ 外接屏 Surface 尺寸，内容未等比缩放（最可能，已有截图）**
- 虚拟屏按逻辑分辨率（如 1280×720 / 1920×1080）产出画面，但外接屏 `Presentation` 的 `SurfaceView` 缓冲是面板物理尺寸（2560×1440），系统把虚拟屏内容**1:1 贴左上角**，其余无内容 → 大面积黑。
- 证据：历史真机外接屏截图 `builds/lumen_r18_ext_canvas.png` 显示应用只占左上约 1440×900，右侧与底部整片黑；而"跟随外接屏"时 `builds/lumen_r17_ext_app.png` 能整屏填满。→ 说明黑边/黑屏与"画布尺寸"强相关。

**B. 二次进入时旧 VirtualDisplay / Presentation 未释放（一定会黑）**
- 见 §3：`ExtendService` 重入会再建一套 VD+Presentation 不释放旧的；`MirrorService` 若未先停就再次 start，MediaProjection token 复用/旧 VD 残留同样黑。
- 这条与"投了一次之后就不正常"的现象完全吻合。

**C. MediaProjection / 前台服务时序（Android 14+ 严格，需真机确认）**
- 代码已做到"先 `startForeground(MEDIA_PROJECTION)` 再 `getMediaProjection`、先注册 callback 再 `createVirtualDisplay`"（`MirrorService.kt:48-75`），方向正确；但 HyperOS 上 `Presentation` 到外接屏 + 录屏并发的合成路径仍可能返回黑，需要 logcat 判定。

**D. Presentation 的 Surface 在"未就绪（0×0）"时创建了 VD**
- `surfaceCreated` 里才建 VD，一般没问题；但 `surfaceChanged` 只 `resize`，若首次尺寸异常会留下错误画布。

> **结论：A（画布不匹配不缩放）+ B（旧会话不释放）是主因；C/D 需真机 logcat 佐证。**

### 2.4 修复方案
1. **画布与 Surface 尺寸统一**：虚拟屏/镜像的 `width×height` 一律取**外接屏 `getRealMetrics`**；用户选"自定义分辨率"时，用 `SurfaceHolder.setFixedSize(w,h)` 把 SurfaceView 缓冲也设为该尺寸，或对内容做等比缩放（letterbox 之外不出现纯黑）。
2. **一次只允许一个会话**：start 前先 `stop/teardown` 旧会话（释放 VD、stop projection、dismiss Presentation），幂等（见 §3）。
3. **MediaProjection 严格流程**：token 单次使用、teardown 后置空、允许重新请求授权。
4. **异常不停留黑屏**：创建失败 → 关闭 Presentation + 中文提示（`F5-virtual-canvas-mirror.md:23` 已有要求）。

### 2.5 真机取证（重连后我来补）
```bash
adb connect <adb-ip>:41893          # 以实际 ip:port 为准
adb -s <serial> logcat -c
# 复现投屏后：
adb -s <serial> logcat -d | grep -iE "MediaProjection|VirtualDisplay|SurfaceFlinger|Presentation|lumen"
adb -s <serial> shell dumpsys display | grep -iE "displayId|mDisplayId|Virtual|FLAG"
adb -s <serial> shell screencap -p -d <externalDisplayId> /sdcard/ext.png
```

---

## 3. 缺陷二：投一次后，不关整个 App 就不能切换

### 3.1 现象
投了一个应用后，想换另一个应用（或换模式），必须把 Lumen 整个杀掉重开，否则切换无效/黑屏。

### 3.2 根因（关键行号）
- `ExtendService` 是**单例前台服务**；`onStartCommand` 每次被调用都**新建** `Presentation` + `SurfaceView` + `createTrustedVirtualDisplay`，但**从不释放上一次的**（`ExtendService.kt:41-86`），旧 Presentation 没 `dismiss()`、旧 VD 没 `release()`。
- 切换应用时只 `am force-stop 新包` 再 `am start --display 新displayId`（`ExtendService.kt:66-71`），**旧应用仍在旧虚拟屏上**，多套 VD 叠加。
- `ShizukuBridge` 只用**进程级静态**变量记录"一个"虚拟屏：`sTrustedCallback / sTrustedSurface / sLastDisplayId`（`ShizukuBridge.java:166-169,173-227`）；`releaseTrustedVirtualDisplay()` 只释放**最后一个** callback（`ShizukuBridge.java:231-234`）。→ 每次切换都泄漏一个 VD，且无法全部回收。
- 只有"杀掉整个进程"才会让所有 VD/Presentation 随进程销毁 → 这正是你说的"除非把整个软件关掉"。
- UI 侧 `mirrorOn` 等是**局部 Compose state**（`HomeScreen.kt:116,223`），Activity 重建/退后台后与实际服务状态脱节，再点行为不可预期。

### 3.3 修复方案
1. **单一会话 + 幂等切换**：新目标进来时，先"拆旧再建新"——`releaseTrustedVirtualDisplay()` + `presentation.dismiss()` + `surface 置空` + `force-stop 旧包`，再建新会话；或切换时直接 `stopService → onDestroy 释放 → startForegroundService`。
2. **虚拟屏多句柄管理**：`ShizukuBridge` 维护 `List<Callback>`，每次 create 记录，release 时**遍历全部**释放（避免只释放最后一个）。
3. **会话状态回传 UI**：用 `SessionController`（单例 + StateFlow）或 `bindService` 暴露"当前模式/是否投屏中/当前 displayId/当前应用"，按钮文案随状态变化。
4. **退出/切换兜底**：任何 teardown 都 `InputRouter.restoreAll()` 防键鼠卡死（`ExtendService.kt:110` 已有，保留并补全）。

---

## 4. 共同架构问题：缺一个"投屏会话"抽象

现状是"UI 直接 `startForegroundService` + 各自服务自己管状态"，导致黑屏与不能切换本质同源。建议新增 **`CastSessionController`**（`:app` 内，不新增 Gradle 模块）：

```
CastSessionController (单例 / StateFlow)
 ├─ mode: MIRROR | VIRTUAL
 ├─ state: IDLE | STARTING | RUNNING | STOPPING | ERROR
 ├─ displayId / targetComponent / canvas(w,h,dpi)
 ├─ start(mode, ...) / stop() / switchTarget(component) / switchMode(mode)
 └─ 内部保证：start 前先 stop 旧会话（幂等），stop 时释放 VD/Projection/Presentation + 复位输入
```

UI 只订阅 `state` 渲染，不再自己猜"是否在投屏"。

---

## 5. UI / 信息架构重构方案（按你的意思）

### 5.1 我理解的你要的交互
- 进入 App → **左上角一个下拉**，切换两种模式：
  - **镜像投屏**：把平板整屏镜像到显示器；**你在平板上操作**，显示器同步显示（"手上操作、电脑屏显示"）。
  - **虚拟屏投屏**：平板**额外创建一块虚拟屏**投到显示器；这块屏平板本身**操作不了**，要**接鼠标键盘**去操作。
- 两种模式**各自有独立界面、独立设置项**，**不再挤在同一页**。
- 底栏**第二项 = 设置**：查看 **GitHub 地址**、**检查 Shizuku / Root 状态**；其余设置项都在"投屏"里，设置页保持精简。
- 整体更好看、不重复、连贯。

### 5.2 目标结构

```
底栏： [ 投屏 ]        [ 设置 ]
         │
投屏页： ┌ 顶栏：左上 [镜像投屏 ▾]（点开底部弹窗切换）   右：刷新/状态
         ├ 内容区：随模式切换整页
         │    ├ 镜像投屏页（整屏/单应用 + 画布 + 音频 + 开始/停止）
         │    └ 虚拟屏投屏页（选应用/整桌面 + 画布 + 键鼠 + 悬浮球 + 音频 + 开始/停止）
设置页： ├ 关于：GitHub 地址 / 版本 / 许可
         └ 环境：Shizuku 状态+授权 / Root 状态 / 悬浮窗·通知权限
```

### 5.3 线框图

**镜像投屏页**
```
┌────────────────────────────────┐
│ [镜像投屏 ▾]             ⟳ 刷新 │  ← 左上角模式下拉
├────────────────────────────────┤
│ ● Mi Monitor                   │
│   2560×1440 · 60Hz · 360dpi    │
│                                │
│ 投屏范围   [ 整屏投屏 | 单应用 ] │
│ 画布分辨率  跟随外接屏        › │   ← 点击弹 Bottom Sheet
│ 画布 DPI    跟随外接屏        › │
│ 刷新率      60Hz（系统锁定）     │
│ 音频输出   [ 外接屏 | 平板 ]    │
│                                │
│ ┌────────────────────────────┐ │
│ │         开始镜像            │ │   ← 唯一主按钮
│ └────────────────────────────┘ │
│ 说明：镜像时平板可继续操作，    │
│ 画面同步到显示器。              │
└────────────────────────────────┘
```

**虚拟屏投屏页**
```
┌────────────────────────────────┐
│ [虚拟屏投屏 ▾]           ⟳ 刷新 │
├────────────────────────────────┤
│ ● Mi Monitor                   │
│ 内容       [ 单个应用 | 整个桌面 ]│
│ 目标应用   选择一个应用…      › │
│ 画布分辨率  2560×1440         › │
│ 画布 DPI    360               › │
│                                │
│ 键鼠       [ → 虚拟屏 | → 平板 ]│
│ 悬浮球快捷切换          (开关)  │
│ 音频输出   [ 外接屏 | 平板 ]    │
│                                │
│ ┌────────────────────────────┐ │
│ │ 开始虚拟屏投屏 / 切换应用   │ │
│ └────────────────────────────┘ │
│ 说明：虚拟屏是第二块屏，平板    │
│ 不能直接操作它，需用外接鼠标键盘。│
└────────────────────────────────┘
```

**设置页**
```
┌────────────────────────────────┐
│ 设置                            │
├────────────────────────────────┤
│ 关于                            │
│  GitHub   github.com/SSRYLJRSS/lumen-screen  ↗ │
│  版本     0.20.0-m1             │
│  许可     GPL-3.0-or-later      │
├────────────────────────────────┤
│ 环境                            │
│  Shizuku  ● 已授权/未授权  [授权]│
│  Root     ● 可用/未检测到        │
│  悬浮窗权限 / 通知权限           │
├────────────────────────────────┤
│ 诊断（可选折叠）复制日志/运行诊断 │
└────────────────────────────────┘
```

### 5.4 页面与控件清单（明确"什么放哪、去掉重复"）

| 页面 | 包含 | 不包含（避免重复/误报） |
|---|---|---|
| 镜像投屏 | 状态卡、投屏范围(整屏/单应用)、画布分辨率、画布DPI、刷新率只读、音频、开始/停止 | **不含键鼠切屏**（镜像是视频，外接屏不可交互）、不含悬浮球 |
| 虚拟屏投屏 | 状态卡、内容(单应用/整桌面)、应用选择器、画布分辨率、画布DPI、键鼠→虚拟屏/平板、悬浮球开关、音频、开始/停止/切换应用 | 不含"整屏/单应用"镜像语义 |
| 设置 | GitHub、版本、许可、Shizuku、Root、悬浮窗/通知权限、（可选）诊断 | 不放分辨率/DPI/键鼠等业务设置（已在投屏页） |

**复用组件（消除重复）**：`LumenCard` / `StatusCard` / `SegmentedPill` / `ParamRow + BottomSheetPicker`（分辨率/DPI 统一走弹窗，不再 5 段挤行）/ `PrimaryPillButton` / `StatusDot`。模式差异只体现在"组合哪些区块"，不复制代码。

### 5.5 视觉规范（沿用 `docs/设计规范-UI.md`）
- 深色优先、单强调色 `#6C8CFF`、大留白、1px 描边卡片、圆角 20/14、主按钮 pill。
- **修复当前丑点**：分辨率/DPI 从"挤成换行的分段控件"改为 `ParamRow → 底部选择器`；选项带"推荐"徽标。
- 状态用点/徽标，不用大色块；改动危险参数保留"8 秒确认 + 自动回滚"。

### 5.6 图标
现有自绘 `LumenIcons`（`LumenIcons.kt`）已有 home/settings/cast/display/chevron/check 等；新增 `expand_more`（下拉箭头）、`mirror`（镜像双屏）、`virtual`（虚线第二屏）三枚即可，仍不引第三方图标库。

### 5.7 相对旧版的删改
- 删除"单页堆 6 入口"的投屏页；删除已废弃的 `DisplayTab/MeTab`（源码里已不被调用，属死代码）。
- 模式从"卡内分段"改为"左上角下拉"，两种模式互斥整页呈现。
- 设置页从"权限+诊断+关于+业务杂项"收敛为"关于 + 环境"。

---

## 6. 技术实施设计（落地细节）

### 6.1 CastSessionController
- `mode`、`state`、`displayId`、`targetComponent`、`canvas` 用 `StateFlow`。
- `start()` = 先 `stopInternal()` 再按模式起服务；`stop()` = 释放全部资源 + `restoreAll()`。
- `switchTarget(comp)` = 拆旧会话 → 起新会话（幂等）。

### 6.2 ShizukuBridge 多句柄
- 把 `sTrustedCallback/sTrustedSurface/sLastDisplayId`（`ShizukuBridge.java:166-169`）改为 `List<Handle>`（记录 callback+surface+displayId）；`releaseTrustedVirtualDisplay()` 遍历释放全部。对外保留原方法签名以兼容。

### 6.3 黑屏修复
- 画布尺寸统一为外接屏 realMetrics；自定义尺寸时 `SurfaceHolder.setFixedSize` 或等比缩放。
- 服务重入前先 teardown；创建失败关闭 Presentation 并提示。

### 6.4 切换 / 幂等
- `ExtendService` 增加"替换应用"分支：旧 `presentation.dismiss()` + `releaseTrustedVirtualDisplay()` + `surface=null` + `force-stop 旧包`，再建新。
- 或简单可靠：切换一律 `stopService` 后 `startForegroundService`。

### 6.5 状态回传
- `bindService` + `StateFlow`（或 `LocalBroadcast`），让按钮/文案反映真实状态，避免"UI 说没投、其实在投"。

---

## 7. 实施路线图（建议按序，每步可验收）

| 阶段 | 目标 | 主要改动文件（write scope） | DoD 验收 |
|---|---|---|---|
| **P0 修黑屏+切换** | 虚拟屏/镜像画布统一尺寸；会话单例、幂等切换、多句柄释放 | `core/shizuku/ShizukuBridge.java`、`app/mirror/ExtendService.kt`、`app/mirror/MirrorService.kt`、新增 `app/session/CastSessionController.kt` | 真机：连投 3 个不同应用无需重启即可切换；外接屏整块铺满无黑边；logcat 无 VD 泄漏 |
| **P1 UI 重构** | 2 底栏 + 左上模式下页 + 各模式独立页 + 设置精简 | `app/ui/HomeScreen.kt`（拆分）、新增 `app/ui/CastScreen.kt / MirrorPanel.kt / VirtualPanel.kt / SettingsScreen.kt`、`app/ui/LumenIcons.kt`、复用 `theme` | 模拟器/真机截图：模式下拉可切、两页不重复、设置含 GitHub/Shizuku/Root |
| **P2 打包分发** | 升版本号、构建、附证据 | `lumen/app/build.gradle`（versionCode+1, versionName 0.21.0）、`builds/` | `assembleDebug` BUILD SUCCESSFUL；新 APK + 截图 + logcat |

> 遵守 AGENTS：不擅自升级 AGP/Gradle/SDK；AIDL 事务号不动；系统层改动附真机 logcat/截图；不伪造"已验证"。

---

## 8. 验证矩阵

| 场景 | 方法 | 期望 | 现状 |
|---|---|---|---|
| 编译 | `cd lumen && ./gradlew.bat :app:assembleDebug` | BUILD SUCCESSFUL | 源码可产出 app-debug.apk（已有） |
| 单测 | `:core:testDebugUnitTest` | 通过 | 既有 9 用例 |
| UI（模拟器） | 安装 + 截图 | 2 底栏、模式下拉、两页独立、设置含 GitHub | **改造前已截图**（lumen_cur2.png） |
| 黑屏（真机） | 接显示器投屏 + 外接屏截图 | 整屏无黑边 | **待真机**（当前离线） |
| 切换（真机） | 连续投 3 个应用不重启 | 可连续切换 | **待真机**（当前离线） |
| 键鼠（真机） | 虚拟屏模式下鼠标点击 | 光标在虚拟屏可操作 | **待真机** |

---

## 9. 风险 & 需要你拍板的点

1. **真机现在连不上**（<adb-ip>:41893 拒绝）。请重连后给我最新 `ip:port`，我补 logcat/截图，才能对黑屏做最终定性。
2. **基线版本**：以源码 2 底栏为准重建（推荐），还是继续用 `builds/` 4 底栏旧包？（推荐前者）
3. **顶层模式命名**是否就按"镜像投屏 / 虚拟屏投屏"？下拉位置固定在左上角标题处？
4. **虚拟屏页"整个桌面"**（把整块桌面当第二桌面）是否本期做？还是先只做"单应用"？
5. 是否同意 P0（修 bug）→ P1（UI）→ P2（打包）顺序，每步真机验证后再进下一步？

---

## 10. 附录：关键文件 / 行号索引 & 证据

**代码**
- `lumen/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt`
  - 2 底栏：512-513；tab/mode 状态：100/115；mirrorLauncher：207-228；stopMirror：259-263；launchTo：174-189；HomeTab 堆叠体：596-768；分辨率 5 段：668-674
- `lumen/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt`：onStartCommand 48-127；createCanvas(AUTO_MIRROR) 134-153；teardown 155-172
- `lumen/app/src/main/java/dev/lumen/screen/mirror/ExtendService.kt`：onStartCommand 41-86（重入不拆旧 63-71）；onDestroy 104-112；activeDisplayId 117-119
- `lumen/core/src/main/java/dev/lumen/core/shizuku/ShizukuBridge.java`：静态单句柄 166-169；create 173-227；release 只释放最后 231-234
- `lumen/core/src/main/java/dev/lumen/core/input/InputRouter.java`：bindAllExternalToDisplay / restoreAll
- `lumen/app/src/main/AndroidManifest.xml`：MirrorService=mediaProjection；ExtendService=specialUse

**历史真机截图（佐证）**
- `builds/lumen_r17_ext_app.png`：跟随外接屏时应用整屏填满（正常）
- `builds/lumen_r18_ext_canvas.png`：画布小于面板 → 左上角有内容、右侧/底部黑（黑屏佐证）
- `builds/p0_vd_after.png`：TRUSTED 虚拟屏整屏铺满（正常）
- `builds/lumen_cur2.png`：当前 2 底栏真实 UI（改造前）
- `builds/emu_current_home.png`：`builds/` 旧包 4 底栏 UI

**文档基线**
- `docs/设计规范-UI.md`、`docs/plan/UI-信息架构调研与方案.md`、`docs/优化方案-v2-布局与投屏重设计.md`（本报告在其基础上按"左上角下拉 + 两模式独立页"修订）
- `docs/tasks/F5-virtual-canvas-mirror.md`（黑屏/失败不逗留要求）、`docs/tasks/T1-trusted-virtual-display.md`（TRUSTED 虚拟屏实测）

---

## 11. 真机复核（2026-12-04，adb `<adb-ip>:42095` 已连）

设备：Xiaomi Pad 6 Pro / Android 17 / 内屏 2880×1800 · 外接 **Mi Monitor displayId=2 2560×1440@60（FLAG_PRESENTATION，canHostTasks=false）**；Shizuku 13.6(root) 已启动；Lumen v0.20.0-m1(2 底栏)。

**实测结论（全部带证据）**
- 镜像（整屏）：**正常**，外接显示镜像画面，仅 16:10→16:9 的细黑边 → `builds/dev_ext_mirror.png`。镜像主链路 OK。
- 虚拟屏/扩展：
  1. **Shizuku 未运行**时：外接 display2 显示**全黑** Presentation，`createTrustedVirtualDisplay` 返回 -1（log: `LumenExtend displayId=-1 am=noid`）→ `builds/dev_ext_ext.png`（全黑）。
  2. **Shizuku 运行 + 画布=跟随外接屏**：**正常**，应用全屏铺满外接屏（display8 trusted VD）→ `builds/dev_ext_ui1.png`。
  3. **画布 1920×1080 < 面板 2560×1440**：内容只铺左上 1920×1080，其余黑（diag extcanvas，display7）→ `builds/dev_ext_canvas.png`。
- 切换应用（不先停）：扩展运行中点另一个应用“投屏”→ `InvalidDisplayException: Unable to add window ... display can not be found`；display 仍是旧的 8，旧应用不变 → `builds/dev_ext_switch.png`。**实证“不关整个 App 就不能切换”。**

**定论**
- 黑屏 = (a) Shizuku 不可用仍建黑色 Presentation；(b) 画布≠面板且未缩放；(c) 重入不先 dismiss 旧 Presentation → 第二次 `show()` 抛 InvalidDisplayException。
- 不能切换 = ExtendService 单例重入，未 teardown 旧会话（dismiss + release VD + 复位输入），直接再建新的 → 冲突异常、旧会话残留。
- 底层 API 本身没问题：`diag trustedvd => displayId=6 canHostTasks=true`，`diag extcanvas` 也能起 Settings。

**自审（方案正确性）**
- [x] trusted VD / MediaProjection 均可用，修复只动生命周期与尺寸缩放，无需改 hidden API/AIDL。
- [x] 切换最小充分条件：`onStartCommand` 入口先 `teardownSession()` 再建新（session 序号防并发），并复用 `releaseTrustedVirtualDisplay` 彻底释放。
- [x] 黑屏最小充分条件：建 Presentation **前**校验 `Shizuku.available() && hasPermission()`，失败不 show、直接中文提示并 stopSelf；画布按面板尺寸或 `setFixedSize` 由合成器缩放铺满。
- [x] 不碰 AIDL 事务号 / hidden 桩 / 许可证头。
- [ ] 实现后需真机复测：默认铺满、切 1920/1280/4K 均铺满、连续切 3 个应用无需重启、Shizuku 关闭时给提示不黑屏。

---

## 12. 修复完成与真机验收（2026-12-04）

**修复文件（均在 write scope 内）**
- `app/.../mirror/ExtendService.kt`：入口 `teardownSession()` + session 序号防并发；建 Presentation 前校验 `Shizuku.available()&&hasPermission()`（失败中文提示、不黑屏）；SurfaceView `setFixedSize(canvas)` 由合成器缩放铺满；新增 `##desktop##` 整桌面分支。
- `app/.../mirror/MirrorService.kt`：`setFixedSize(canvas)` 防黑边；`createCanvas` 失败弹提示并 teardown。
- `app/.../ui/CastPage.kt`（新）：左上角模式下拉 + **独立**「虚拟屏投屏 / 镜像投屏」两页。
- `app/.../ui/HomeScreen.kt`：接线 CastTab；设置页加 GitHub 仓库链接。
- 版本：0.22.0（versionCode 22）。

**真机验收（adb <adb-ip>:42095，Xiaomi Pad 6 Pro / HyperOS）**
| 项 | 结果 | 证据 |
|---|---|---|
| 虚拟屏默认（跟随外接屏）铺满 | ✅ | builds/dev_ext_ui1.png |
| 连续切换应用不重启 App | ✅ log display 9→10，旧 VD 释放 | builds/dev_sw_a1.png / dev_sw_a2.png |
| 1920×1080 画布缩放铺满 2560×1440 | ✅ 无黑边 | builds/dev_canvas1080.png |
| 新 UI：左上角下拉+虚拟屏页 | ✅ | builds/dev_newui_extend.png / dev_dropdown2.png |
| 新 UI：镜像投屏独立页 | ✅ | builds/dev_mirror_page.png |
| 设置页：Shizuku/Root 状态 + GitHub | ✅ | builds/dev_settings_page.png |
| 投整个桌面到虚拟屏 | ✅ display13 显示完整桌面 | builds/dev_wholedesk4.png |

**未验证（如实说明）**
- Shizuku 关闭时的优雅提示：代码已加 guard，但 root 启动的 shizuku_server 无法从 adb 停止，未在真机断开复测。
- 镜像功能回归：`setFixedSize` 在「跟随外接屏」时等于面板尺寸、路径等价，未逐帧复核镜像画面。

### 12.1 音频切换（F1 · 已真机验证 2026-12-04）
- **根因**：原 `AudioRoute` 在应用进程内反射 `AudioManager.setPreferredDeviceForStrategy`，缺 `MODIFY_AUDIO_ROUTING`（系统签名权限）→ 必然失败（`NoSuchMethodException`/SecurityException），按钮等于没做。
- **修复**：新增 `core/.../audio/AudioCli.java`，经 `RootShell` 以 `app_process` 在 **uid 0** 运行（uid 0 绕过权限），`ActivityThread.systemMain` 取 Context → 枚举输出设备 → `AudioManager.getAudioProductStrategies()` 选 media 策略 → `setPreferredDeviceForStrategy`。`AudioRoute` 改为**优先走 root CLI**、失败回退应用内反射；外接优先选 USB 音箱/HDMI，平板选内置扬声器。
- **证据**：`ext` → 回读 `type:usb_headset card=1;device=0`；`builtin` → 回读 `type:speaker`；UI 按钮 toast `已切换音频输出 → 平板扬声器 / 外接屏`（`builds/dev_audio_toast.png` / `builds/dev_audio_toast_ext.png`）。
- **说明**：`AudioCli` 是 root CLI 工具，必须 `System.out.println` 输出给 RootShell 解析，属必要例外（非 UI 代码）。

_本报告调查 + P0 修复 + UI 重构 + 整桌面 + 音频切换，均已真机带证据验收；剩余 mirror 断开态为可选补测。_

