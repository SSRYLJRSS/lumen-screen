# 澎湃 HyperOS 多屏协同特性与底层限制调研

> 调研员：research-hyperos ｜ 目标设备：小米平板（HyperOS 4+，2880×1800 @374dpi）
> 证据来源：本机 `Extend.log`（20,565,719 B）与 `Extend(1).log`（19,945,530 B）两份 logcat；官方文档与公开资料（文末引用）。
> 结论先行：**官方能力覆盖的是"平板↔小米PC/手机的镜像、互传、远程控制"这类私有闭环场景；对"第三方 App 用 Shizuku/root 创建真正的第二虚拟屏（可强制分辨率/DPI、可独立承载 Activity、可绑定输入）"没有任何官方通道，且 HyperOS 在 WindowManager / DisplayModeDirector 两层做了硬限制。自研要做的是官方刻意不开放的那条路。**

---

## 0. 结论摘要（TL;DR）

1. **最致命的一条**：虚拟屏（displayId=2）**根本不能承载任何 Activity**。`WindowManager: Activity launch is not allowed on a display id=2 that cannot host tasks`（Extend.log:177 等，Extend.log 共 117 次 / Extend(1).log 共 134 次），而且**即使调用方是 uid=0/shell（Shizuku）也照样被拒**（`Permission Denial: ... from null (pid=12439, uid=0) with launchDisplayId=2`，Extend.log:6657）。这不是权限问题，是"该 DisplayInfo 被标记为不可承载任务"，root 权限也绕不过，只能改系统侧。
2. **DisplayModeDirector 只认 displayId 0 和 1**：`E DisplayModeDirectorImpl: Invalid displayId: 2, only 0 and 1 are supported`（Extend.log:55 起，Extend.log 798 次 / Extend(1).log 1081 次）。意味着第 2 块以上屏幕拿不到刷新率/显示模式策略管理，帧率会失控或回落，`MirimRefreshRatePolicy` 会以 `reason=externalDisplay` 持续拦截交互触发的刷新率切换（Extend.log:814 起，342/378 次）。
3. **HyperOS 把"额外屏幕"做成了 display 0 上的嵌入窗口**，而不是真正的多 display。实证：`MiuiEmbeddingWindow: isActivityEmbedded ... true Rect(0,0-2880,1800) Rect(1012,0-2880,1800)`（Extend(1).log:711），窗口 `mWindowingMode=miui-magic-windows`（Extend.log:276）。Extend 自己日志也承认 `reconciled cast display from 2 to 0`（Extend(1).log:92318 等 4 处）——投屏/虚拟屏被系统改号回 display 0。
4. **SecurityManagerService 存在虚拟屏拦截钩子，但当前对普通 App 放行**：`isVirtualDisplayActive caller=... target=...` 后紧跟 `isVirtualDisplayActive, should not intercept` 与 `no uiagent display, return`（Extend.log:861/863/864）。这说明拦截是围绕"uiagent 显示"（小爱/系统 AI 显示）设计的，普通虚拟屏当前不拦；但这是**可被系统配置随时收紧的开关**，属于潜在风险点。
5. **官方能力无法覆盖我们的需求**：小米妙享/互传/电脑管家/远程 PC 全部依赖小米账号 + 私有协议 + 白名单设备；有线"平板当副屏"官方走的是 **USB-C DP Alt Mode 硬件直通**（平板当 sink，PC 当 source），与"平板自建虚拟屏向外扩展"方向相反。**自研差异点 = 开源、跨品牌、免账号、可强制分辨率/DPI、可输入绑定**。
6. **绕过可行性**：Shizuku（shell/root uid）**不够**——activity 限制是 display 属性级、uid 无关；真正可行只有 **root + LSPosed/Zygisk 在 system_server 侧 hook**（把 `DisplayInfo.canHostTasks`/flags 改真、把 display 注册进 DisplayModeDirector），或改用**镜像方案**（MediaProjection 采集 + `InputManager.injectInputEvent` 回注，不建真第二屏）。详见第 5 节。

---

## 1. 设备与系统版本（从日志提取）

日志中**没有** `ro.product.model` / `Build.FINGERPRINT` / `ro.build.version.release` 这类 build.prop 全量行（logcat 未打印），可确证的设备特征如下：

| 特征 | 值 | 日志证据 |
|---|---|---|
| 系统 | **HyperOS 4+**（Android X+ 基线） | `hyper_launcher_app: boost_launch_app is not supported on Android X+ with HyperOS 4+`（Extend.log:63945，另 Extend.log:80469/80836/81426 同句） |
| 分辨率 | **2880 × 1800** | `mMaxBounds=Rect(0, 0 - 2880, 1800)`（Extend.log:276 等多处）；`InsetsPolicy ... mFrame=[0,0][2880,74]`（Extend(1).log:540） |
| 逻辑密度 | **374 dpi**（部分窗口 360dpi） | `... w1280dp h800dp 374dpi ...`（Extend.log:276）；Extend 自己的 MainActivity 为 `w1280dp h800dp 360dpi`（Extend.log:5234） |
| 窗口模式 | **miui-magic-windows**（澎湃魔法窗口） | `mWindowingMode=miui-magic-windows`（Extend.log:276、1238、2201、2895、3528；Extend.log 共 22 次） |
| 外设 | 小米触控笔键盘、蓝牙鼠标 | `input routing updated: Xiaomi Smart Pen Keyboard, 3f4f0a0c...`（Extend(1).log:44772）；`BT5.0 Mouse`（Extend(1).log:44805） |
| 折叠/大屏策略 | 有 FoldPolicy、MiuiFreeformModeController、MiuiEmbeddingWindow 服务 | `FoldPolicy: foregroundInfo...`（Extend.log:26）；`MiuiFreeformModeController: notifyOrientationChange...`（Extend.log:4587） |

> 判断：2880×1800、374 逻辑 dpi、`rom` 为 HyperOS 4+、带触控笔键盘，属于 **小米平板 6 / 6 Pro 级 11 寸机型**（同一分辨率档）。因 build.prop 未入日志，不强行断言具体型号。（若需精确型号，建议另跑 `adb shell getprop ro.product.model`。）

---

## 2. 任务 A：官方多屏协同/投屏能力盘点

### 2.1 小米妙享中心 / 小米互传 / 多屏协同

- **机制**：以小米账号为纽带，用 Wi-Fi P2P + 小米私有"Mi Connect/妙享"协议在小米设备（手机/平板/PC/电视）间建立会话，支持文件互传（小米互传）、**投屏/应用投屏操控**、通知同步、音视频接力。澎湃 OS 3 起宣称可对 iPhone/Mac/iPad 做通知同步与应用投屏操控（[小米妙享中心](https://baike.baidu.com/item/%E5%B0%8F%E7%B1%B3%E5%A6%99%E4%BA%AB%E4%B8%AD%E5%BF%83/61723674)）。
- **限制**：①必须登录同一小米账号、设备需在官方支持列表；②纯私有协议，**无公开 SDK 给第三方 App 创建/接管投屏会话**；③以"镜像/应用级投屏"为主，**不是可任意设分辨率的独立扩展屏**；④与华为"多屏协同"不同，小米平板对 Windows/非小米设备**没有原生多屏协同**，走的是 Mi Share 跨屏协作（[pconline 问答](https://www.pconline.com.cn/ask/473310.html)）。

### 2.2 平板作为 PC 副屏 / PC 协同

- **两条官方路径**：
  1. **有线（推荐、最常见）**：USB-C **DP Alt Mode 全功能线**直连笔记本，Windows 直接识别为"第二显示器"，再选"扩展这些显示器"。这是**硬件 DisplayPort 直通**，平板此时是 **sink（显示器角色）**，PC 是 source（[pconline 有线直连方案](https://www.pconline.com.cn/ask/315320.html)、[pconline 扩展屏](https://www.pconline.com.cn/ask/230240.html)）。此路径在系统里对应 displayId=1 的"外部显示"，所以不受本文 displayId=2 那类限制——但方向是"PC→平板当屏"，不是"平板扩展自己"。
  2. **无线/软件：小米电脑管家（Xiaomi Interconnectivity / 互联互通）**：在 PC 装电脑管家后，可把平板作为无线扩展/镜像副屏，实测可到 2K 60Hz；但走私有协议，且**接了平板副屏后笔记本往往无法再外接显示器**，功能二选一（[B 站实测：小米 pad7 无线副屏方案](https://www.bilibili.com/opus/1007091044059185156)）。
- **限制**：电脑管家路径需要小米账号 + 装官方客户端，非小米 PC 上兼容性差，且是**镜像/固定扩展**，不能对第三方 App 暴露"新建虚拟屏 + 强制 DPI + 输入路由"的能力。

### 2.3 平板远程控制 PC / PC 远程控制平板 / 跨设备相机·剪贴板

- **平板远程控制 PC**：Pad 6S Pro / Pad 7 Pro（OS3）已推"远程 PC 控制"，需小米账号绑定、PC 保持供电、支持网络唤醒与文件传输（[抖音功能演示](https://www.douyin.com/shipin/7362804281872828435)、[远程控制应用页](https://app.sharess.cn/page/app/detail?id=Ry4sh%2FSsDAd8N816_3mN1A%3D%3D)）。**走小米云端中继 + 私有串流协议，第三方无法复用。**
- **PC 远程控制平板 / 跨设备相机 / 剪贴板**：属于妙享/互联互通子能力（通知、剪贴板、相机、文件接力），同样账号+白名单封闭。

### 2.4 HyperOS 2/3/4 在显示/窗口上的改动（与开发直接相关）

- **工作台模式（Xiaomi Workstation，官方开发者文档）**：类 PC 交互——应用以 Dock 栏排列、默认窗口化启动、最多同时 4 个窗口、支持窗口自由缩放/智能避让；并支持 **无极窗口 2.0**，通过 `AndroidManifest` 的 `property` 配置 `miui.window.CVW_ENABLED=true` 与 `miui.window.CVW_MODE`（1=全无极、2=竖无极、3=横无极）让 App 自适应任意尺寸（[小米 HyperOS 工作台模式适配指南 pId=2034](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2034)）。**这是唯一对第三方开放的窗口化通道，但仍是 display 0 上的窗口，不是独立屏。**
- **魔法窗口（miui-magic-windows）+ MiuiEmbeddingWindow**：澎湃把多任务/额外内容做成 display 0 上的嵌入窗口（`isActivityEmbedded`、`MiuiEmbeddingWindowService`），即"伪多屏"。日志中所有 Activity（含设置、第三方 App）窗口 `mWindowingMode=miui-magic-windows`、`display=0`。
- **HyperOS 4**：新增"融合设备中心"，多任务更清晰——侧边应用栏快速开小窗、拖拽自由分屏/小窗、任务不打断（[搜狐：澎湃 OS4 细节](https://m.sohu.com/a/1067991675_354896)）。**仍是单 display 内的窗口编排，不是新增逻辑屏。**

### 2.5 官方能力是否覆盖需求？——判断

| 需求要素 | 官方是否提供 | 说明 |
|---|---|---|
| 有线投屏/扩展 | 部分（仅 DP Alt Mode 硬件直通，平板当 sink） | 方向相反，且无法脚本化/强制 DPI |
| 第三方创建虚拟屏 | ❌ | 无公开 API，且 WindowManager 硬拦（见第 3 节） |
| 强制分辨率/DPI | ❌ | 官方只给固定档位，不对第三方暴露 |
| 输入绑定到指定屏 | ❌ | 官方私有输入路由，不开放 |
| 跨品牌/免账号 | ❌ | 妙享/电脑管家/远程 PC 全部小米生态闭环 |
| 开源可二次开发 | ❌ | 全部闭源私有 |

**结论：官方能力不覆盖我们的需求。** 我们自研的差异点正是官方故意不做的：**开源、跨品牌、免账号、真·第二逻辑屏 + 可强制分辨率/DPI + 可把指定输入设备绑定到该屏 + 可跑普通 Activity**。

---

## 3. 任务 B：底层限制（日志实证）

> 说明：下划线引用均为 logcat 原文，行号可直接 `sed -n 'Np' Extend.log` 复核。

### 3.1 `DisplayModeDirectorImpl: Invalid displayId: 2, only 0 and 1 are supported`

**原文**
```
Extend.log:55   11-06 10:04:26.238  2905  3797 E DisplayModeDirectorImpl: Invalid displayId: 2, only 0 and 1 are supported
Extend.log:183  11-06 10:04:26.256  2905  3656 E DisplayModeDirectorImpl: Invalid displayId: 2, only 0 and 1 are supported
（Extend.log 共 798 次；Extend(1).log 共 1081 次，如 Extend(1).log:844 前后成片出现）
```
**含义**：`DisplayModeDirector`（AOSP 里负责为每个 display 计算刷新率/显示模式策略的组件）在澎湃上被改成了**只接受 displayId ∈ {0, 1}**。任何 >1 的 display（第三方虚拟屏必然是 2、3…）拿不到模式策略：系统要么直接丢弃其 mode 请求，要么按默认兜底，**帧率无法被正确管理**。这与 `MirimRefreshRatePolicy: [Intercept] reason=externalDisplay`（Extend.log:814；342/378 次）互为表里——一旦出现"外部显示"，澎湃的刷新率策略就拦截普通交互的刷新率切换（`notifyInteractionStart blocked, type=transition`），导致动画/滚动掉帧。
**对我们影响/绕过**：虚拟屏天生 ≥2，**在无 root 情况下无法让 DisplayModeDirector 认它**。绕法只能是：root 后 hook `DisplayModeDirector` 放宽 id 白名单，或让虚拟屏**复用 display 1 槽位**（极难，id 由 DisplayManagerService 分配）。短期更现实的是**接受虚拟屏无独立刷新率管理**，用固定帧率推流缓解。

### 3.2 `Activity launch is not allowed on a display id=2 that cannot host tasks` + `Permission Denial ... uid=0`

**原文**
```
Extend.log:177   11-06 10:04:26.255  2905  3656 W WindowManager: Activity launch is not allowed on a display id=2 that cannot host tasks
Extend.log:6657  11-06 10:04:51.827  2905  3958 W ActivityTaskManager: Permission Denial: starting Intent { act=android.intent.action.MAIN cat=[android.intent.category.LAUNCHER] flg=0x10000000 pkg=com.netease.uuremote cmp=com.netease.uuremote/com.remote.app.ui.activity.LaunchActivity } from null (pid=12439, uid=0) with launchDisplayId=2
Extend.log:6658  11-06 10:04:51.827  2905  3958 E ActivityStarterImpl: requestSplashScreen error: java.lang.SecurityException: Permission Denial: ... from null (pid=12439, uid=0) with launchDisplayId=2
Extend(1).log:97904 11-06 10:58:08.982 2905 7082 W ActivityTaskManager: Permission Denial: starting Intent { flg=0x10000000 xflg=0x4 cmp=io.github.jqssun.displayextend/.ManagedVirtualDisplayActivity (has extras) } from ProcessRecord{f5ea439 12506:io.github.jqssun.displayextend/u0a326} (pid=12506, uid=10326) with launchDisplayId=2
Extend(1).log:44696 11-06 10:57:00.128 12506 12506 I Extend  : Shizuku launch app failed, result: -1
```
**含义**：这是**最致命**限制。`WindowManager` 在 `ActivityStarter` 阶段就依据 `DisplayInfo.canHostTasks`（由 display 的 flags 决定，如 `FLAG_TRUSTED`/`VIRTUAL_DISPLAY_FLAG_TRUSTED` 缺失即为不可承载任务）直接拒绝在 display 2 上启动 Activity。
- 关键点一：**被拒的两个调用方都不是普通受限 App**——一个 `from null (pid=12439, uid=0)` 是 **Shizuku/shell（uid=0/root 级）**，一个是 **Extend 自己的 `ManagedVirtualDisplayActivity`（uid=10326，自己的进程）**。可见**不是权限/uid 问题，而是 display 属性问题**，给 root 也没用。
- 关键点二：被拦的还包括 `com.netease.uuremote`、`io.github.vvb2060.magisk`（Extend.log:6751）、乃至 Extend 自己的 Activity——说明虚拟屏上"什么都放不上去"。
**对我们影响/绕过**：只要走"建虚拟屏 → 在上面启动 Activity"的经典 Extend 路线，**在澎湃上必然失败**。可行方向：①root + hook `DisplayManagerService` 在创建时给虚拟屏加 `FLAG_TRUSTED`/`canHostTasks=true`；②放弃"承载 Activity"，改为**纯 Surface 呈现**（MediaProjection 采集 + 将帧渲染进虚拟屏 Surface，见 5.2）；③用"镜像"而非"扩展"。

### 3.3 `SecurityManagerService: isVirtualDisplayActive ...` + `no uiagent display, return`

**原文**
```
Extend.log:861  11-06 10:04:28.649  2905  5333 I SecurityManagerService: isVirtualDisplayActive caller=com.android.settings~1000, target=com.android.settings~1000~0
Extend.log:863  11-06 10:04:28.649  2905  5333 I SecurityManagerService: no uiagent display, return
Extend.log:864  11-06 10:04:28.649  2905  5333 I SecurityManagerService: isVirtualDisplayActive, should not intercept
Extend.log:5125 11-06 10:04:45.561  2905  3939 I SecurityManagerService: isVirtualDisplayActive caller=com.miui.home~10152, target=io.github.jqssun.displayextend~10316~0
```
（isVirtualDisplayActive 共 64/66 次；no uiagent display 共 32/33 次）
**含义**：澎湃在 `SecurityManagerService` 里内置了一个**虚拟屏活动检测/拦截钩子**：每次跨 App 启动/焦点切换都会比对 caller/target，并判断是否存在 "uiagent display"。此处日志显示 `no uiagent display, return` → `should not intercept`，即**当前对普通虚拟屏场景是放行的**。注意它拦的是"uiagent 显示"（系统 AI/小爱相关的独立显示），不是拦所有虚拟屏。
**对我们影响/绕过**：这是"隐患开关"而非当前硬墙——今天放行，但**系统更新/策略下发可能随时收紧**（且它天然知道虚拟屏何时活跃）。自研应尽量避免依赖"被 SecurityManagerService 判定为可控虚拟屏"的路径，或做好被拦截的降级。

### 3.4 其他关键 API 核查（grep 结论）

| 关键词 | 日志命中 | 判断 |
|---|---|---|
| `setForcedDisplaySize` / `addNewDisplay` / `freezeDisplayRotation` / `setDisplayProperties` | **0 次** | Extend 未走这些（或未打印）；说明其强制分辨率/DPI 走的是 DisplayManager 虚拟屏参数，而非 wm 命令。也意味着我们无法从日志确认这些 API 在澎湃是否可用，需另行实测。 |
| `createVirtualDisplay` / `VIRTUAL_DISPLAY_FLAG` | **0 次（明文字面）** | 日志未打印字面常量；但 `MediaProjectionService onCreate/onStartCommand`（Extend(1).log:97839/97857）证明虚拟屏由 **MediaProjection + DisplayManager** 创建。 |
| `InputManager.*inject` / `injectInputEvent` | **0 次明文** | 但 `input routing updated: Xiaomi Smart Pen Keyboard / BT5.0 Mouse`（Extend(1).log:44772/44805）、`binding device 33/37` 证明 Extend 通过 **InputManager 设备绑定**做"输入路由到指定屏"。 |
| `magic-window` / `MiuiEmbeddingWindow` / `isSpecificEmbedded` | **大量命中** | 澎湃核心改动：额外内容以"嵌入窗口"跑在 display 0（Extend.log:276；Extend(1).log:711），非真多屏。 |
| `appops` / `WRITE_SECURE_SETTINGS` / `pm grant` / `adb shell` | 仅 `AppOps` 普通日志 / Extend 安装失败 | `AppOpService: ... post_notification should not be set directly`（Extend(1).log:14936）说明 Shizuku 直接改 appop 被系统拒绝——**Shizuku 的 appops 写入路径在澎湃上也不完全通**。 |
| `DisplayDeviceInfo` / `FLAG_TRUSTED` / `FLAG_PUBLIC` / `FLAG_PRESENTATION` | **0 次** | 日志未打印 DisplayInfo flags，无法从日志直接读到虚拟屏 flag；需 root 后 dump `dumpsys display`。 |

### 3.5 决定性辅证：系统把虚拟屏"改号"回 display 0

**原文**
```
Extend.log:89065   11-06 10:32:26.438 27133 27133 I Extend  : reconciled cast display from 2 to 0
Extend(1).log:92318 11-06 10:57:57.494 12506 12506 I Extend  : reconciled cast display from 2 to 0
Extend(1).log:102450 / 122806 同类
```
**含义**：Extend 创建/请求的投屏 display 被系统**重映射回 display 0**。配合 `miui-magic-windows` / `MiuiEmbeddingWindow`，可以确认澎湃的"投屏/扩展"是在 **display 0 内做嵌入窗口**，而非新增独立 display。这就是"看似能投，实则没有第二块逻辑屏"的底层原因，也是为什么"强制 DPI / 独立 Activity / 独立刷新率"全都落空。
**另**：`DisplayModeDirectorImpl: Invalid displayId: 2` 与 `MiuiFreeformModeController ... displayRotation=1 freeformTaskCount=0`、`MI-SF: SetActiveDisplayId is 4630947200012256898`（Extend(1).log 邻近 92318）共同说明：**澎湃只维护 0/1 两个 display 的真实策略，虚拟屏在其模型外。**

---

## 4. 官方能力 vs 自研：差异点定位

| 维度 | 小米官方（妙享/电脑管家/工作台/远程PC） | 我们自研（Extend 路线） |
|---|---|---|
| 协议 | 私有、账号绑定、白名单 | 开放（USB/ADB/网络） |
| 生态 | 仅小米设备 | 跨品牌/跨 ROM |
| 屏幕语义 | 镜像 / 固定扩展 / 单 display 内窗口 | 目标：真·独立逻辑屏（可扩展桌面） |
| 分辨率/DPI | 固定档位，不开放 | 目标：任意强制分辨率/DPI |
| 输入 | 私有路由 | 目标：InputManager 设备绑定到指定屏 |
| 开发/改造 | 闭源 | 开源可二次开发 |
| 当前澎湃可用性 | ✅（官方特权） | ❌ 被 WindowManager/DisplayModeDirector 硬拦 |

**一句话**：官方卖的是"生态内体验闭环"，我们做的是"开放、可编程、跨生态的扩展屏工具"——定位互补而非重叠；但**必须在系统限制上找到可落地的技术路径**。

---

## 5. 绕过思路与可行性评估（Shizuku / root）

### 5.1 Shizuku（shell/root uid）够不够？——**不够**
证据：`Permission Denial ... from null (pid=12439, uid=0) with launchDisplayId=2`（Extend.log:6657）与 `Shizuku launch app failed, result: -1`（Extend(1).log:44696）。**activity 拒绝是 display 属性级（canHostTasks=false），与调用 uid 无关**；Shizuku 最多给 shell/root uid，改不了 DisplayInfo 的 flag，所以经典"虚拟屏上跑 Activity"的路线在澎湃上走不通。此外 `AppOpService ... should not be set directly`（Extend(1).log:14936）显示 Shizuku 直改 appop 也被系统挡。

### 5.2 现实可选路径（按可行性排序）

1. **镜像方案（无需第二屏，最稳）**：不建"承载 Activity 的第二屏"，改用 **MediaProjection 采集平板/指定 App 画面 → 编码 → 有线/USB 推到对端**，输入用 `InputManager.injectInputEvent` 回注。规避了 `cannot host tasks` 与 `displayId: 2` 全部限制；代价是"镜像"而非"扩展"，无法在第二屏上开独立 App。（本仓库已有 `android-display-mirror` 分支/APK 可对照。）
2. **工作台/自由窗口方案（官方开放面）**：利用工作台模式 + 无极窗口（`miui.window.CVW_ENABLED/CVW_MODE`，[官方文档](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2034)）做"类 PC 多窗口"，在 display 0 内实现多窗口布局；不是真扩展屏，但**零 hack、跨版本稳**，适合做"轻量桌面模式"。
3. **root + 系统侧 hook（唯一能做真扩展屏的路）**：root 后用 LSPosed/Zygisk **hook `DisplayManagerService` / `WindowManagerService`**，在创建虚拟屏时置 `DisplayInfo.flags |= FLAG_TRUSTED`（或 `canHostTasks=true`），并让 `DisplayModeDirector` 接受该 displayId；再把该 display 注册进输入路由。**风险**：需解锁 BL+root、随系统版本维护 hook 点、过 SafetyNet/完整性校验，不能作为大众版默认方案。
4. **自定义 ROM / AOSP 侧修改（终极但重）**：直接在 `DisplayManagerService`、`DisplayModeDirector`、`ActivityStarter` 打补丁，做成系统级"第二屏"能力。适合开发者自用/深度定制，不适合分发给普通用户。

### 5.3 结论
- **无 root 的"三方 App 真扩展屏"在 HyperOS 4+ 上不可行**（WindowManager 硬墙 + DisplayModeDirector 白名单 + 改号回 0）。
- **可交付的默认方案 = 镜像（5.2-1）**；**进阶方案 = root + hook（5.2-3）**；**官方合规面 = 工作台多窗口（5.2-2）**。
- 与产品沟通时需明确：想做"真扩展屏"，要么接受 root，要么改做镜像；不能既无 root 又要独立第二屏。

---

## 6. 附录：复核命令与统计

```bash
# 行号证据复核（在 F:\vibecode\touping 下）
sed -n '55p;177p;6657p;861p;863p;864p' Extend.log
sed -n '844p;92318p;97904p;44696p;711p;814p' "Extend(1).log"

# 统计（Extend.log / Extend(1).log）
grep -c "Invalid displayId: 2"                       # 798 / 1081
grep -c "cannot host tasks"                          # 117 / 134
grep -c "Permission Denial: starting Intent"         #  15 /  16
grep -c "isVirtualDisplayActive"                     #  64 /  66
grep -c "no uiagent display"                         #  32 /  33
grep -c "miui-magic-windows"                         #  22 /   3
grep -c "MirimRefreshRatePolicy: \[Intercept\] reason=externalDisplay"  # 342 / 378
grep -c "reconciled cast display"                    #   2 /   3
```
> 备注：`setForcedDisplaySize / addNewDisplay / freezeDisplayRotation / createVirtualDisplay / VIRTUAL_DISPLAY_FLAG / FLAG_TRUSTED / FLAG_PUBLIC` 在两份日志中**均无字面命中**，需 root 后 `dumpsys display` / `dumpsys window` 进一步确认。

---

## 7. 引用来源

- 小米妙享中心（功能与 OS3 跨端互操作）：https://baike.baidu.com/item/%E5%B0%8F%E7%B1%B3%E5%A6%99%E4%BA%AB%E4%B8%AD%E5%BF%83/61723674
- 小米平板无原生"多屏协同"，走 Mi Share（pconline 问答）：https://www.pconline.com.cn/ask/473310.html
- 平板当副屏：USB-C DP Alt Mode 有线直连（pconline）：https://www.pconline.com.cn/ask/315320.html 、https://www.pconline.com.cn/ask/230240.html
- 小米电脑管家 / 无线副屏实测 2K60、与外接显示器二选一（B 站）：https://www.bilibili.com/opus/1007091044059185156
- 平板远程控制 PC 功能演示（抖音）：https://www.douyin.com/shipin/7362804281872828435 ；远程控制应用页：https://app.sharess.cn/page/app/detail?id=Ry4sh%2FSsDAd8N816_3mN1A%3D%3D
- HyperOS 4 多任务/融合设备中心（搜狐）：https://m.sohu.com/a/1067991675_354896
- 小米 HyperOS 工作台模式适配指南（官方开发者文档）：https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2034
