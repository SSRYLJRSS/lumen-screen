# 外部开源投屏方案调研（有线投屏 / 虚拟显示 / 单应用 / 键鼠路由 / 双屏）

> 目标：为小米平板（Android/HyperOS 4+，骁龙，2880x1800@374dpi）开发开源免费"有线投屏"软件提供技术选型依据。
> 我们的 4 个核心功能：
> **F1** USB 有线投屏到 PC/显示器，可调分辨率/DPI/方向/帧率/音频；
> **F2** 单应用投屏（某 App 单独投到另一块屏，平板本地仍能用别的 App，双显独立）；
> **F3** 平板悬浮窗，一键把键鼠焦点在被投 App 与平板 UI 之间切换；
> **F4** 第二模式：虚拟左右双屏（左=平板、右=PC），共用一套键鼠。
> 记录时间：2026-11-06。许可证以各仓库 LICENSE 文件为准，落地前需二次核对。

---

## 0. 结论速览（TL;DR）

1. **scrcpy 3.x/4.0 是 F1+F2 的最佳底座，并且"单应用投屏 + 平板上继续用别的 App"原生可做到**：`--new-display` 创建的是**独立虚拟显示**，与主屏互不干扰；`--start-app=<包名>` 只在该虚拟屏里启动指定 App。主屏（平板本地）继续跑别的 App，这就是"像两块屏"。许可证 **Apache-2.0**，商用友好，可直接 fork。
2. **F3（焦点切换悬浮窗）scrcpy 没有现成功能**，但可行：scrcpy 控制协议里每条输入事件都带 `displayId`，服务端用隐藏 API `InputManager.injectInputEvent()` 注入。我们只需在平板上做一个悬浮窗 + 一个小的控制通道，决定输入注入到哪个 `displayId`，即可实现"点一下把键鼠焦点切回平板/切回被投 App"。工作量中等。
3. **F4（左=平板、右=PC，共用键鼠）是最难的一环**：需要同时在平板上产生"主屏 + 一个送到 PC 的虚拟扩展屏"，并让一套键鼠在两者间流转。可复用 scrcpy 的"多 display 会话"与输入路由改造；也可参考 connect-screen 的"扩展/双屏异显"模式。
4. **"PC 作显示端"有两条成熟路径**：① 直接跑 **scrcpy 客户端**（PC 端现成、跨平台、低延迟）；② 在平板跑 **GameStream/Moonlight 兼容服务端**，PC 端用 **Moonlight** 客户端 —— 后者已有开源实现（connect-screen / PYLPlus），并且天然支持"手机作 host、PC 作显示 + 反向输入"。
5. **最强参照物是 connect-screen（屏易连）/ jqssun 的 Extend / PYLPlus**：它们几乎覆盖了 F1/F2 以及"有线 USB、虚拟屏、单应用、Shizuku 提权、/dev/uinput 虚拟手柄、Moonlight 兼容、音频 REMOTE_SUBMIX"。但都是 **GPL-3.0**，代码级复用会传染，我们的项目需同样 GPL-3.0 开源（这与"开源免费"目标一致，可接受）。

---

## 1. scrcpy（Genymobile）—— 首选底座

- 链接：https://github.com/Genymobile/scrcpy ；文档：`doc/virtual-display.md`、`doc/develop.md`、`doc/otg.md`
- 许可证：**Apache-2.0**
- 生态：QtScrcpy（GPL-3.0）、guiscrcpy（GPL-3.0）、Escrcpy（GPL-3.0）、Android-PC 类工具多为 scrcpy 壳。

### 1.1 架构（决定我们怎么接）
- **双端**：客户端（PC，SDL + FFmpeg，负责解码与显示）；服务端（设备上的 Java 程序，dex 打包成 `scrcpy-server.jar`，通过 `app_process` 以 **shell 权限**运行，无需 root，只需开 USB 调试 / 或 root）。
- **三套独立 socket**：video、audio、control（可任意禁用，但不能全禁）。默认通过 `adb reverse localabstract:scrcpy_<SCID> tcp:27183` 建立隧道（角色反转：PC 监听、设备回连，避免竞态）。
- **视频**：服务端 MediaCodec 编码（h264/h265/av1/vp8/vp9），PC 端 FFmpeg 解码。**音频**：OPUS/AAC/FLAC/raw，`--audio-source=mic` 可录麦克风。**控制**：唯一双向 socket，输入事件下发 + 设备剪贴板回传。
- **版本严格匹配**：协议不兼容，客户端与服务端版本必须一致（当前 develop 文档标注 4.0）。
- **输入注入**：服务端用隐藏 API `InputManager.injectInputEvent()`；或改用 HID 直通：`--keyboard=uhid/aoa`、`--mouse=uhid/aoa`、`--gamepad=uhid/aoa`。
- **OTG 模式**：`scrcpy --otg` 走 AOA，**完全不需要 adb**（只需 USB 连接），但会禁用 video/audio，仅做键鼠/手柄——纯"当物理键鼠"用。

### 1.2 关键能力：`--new-display` + `--start-app`（直接支撑 F1/F2）
```
scrcpy --new-display=1920x1080            # 新虚拟显示（独立于主屏）
scrcpy --new-display=1920x1080/420        # 指定 420 dpi
scrcpy --new-display --start-app=org.videolan.vlc   # 只在该虚拟屏启动 VLC
scrcpy --new-display=1024x768 --start-app=com.android.settings --flex-display  # 自适应窗口
scrcpy --new-display --no-vd-destroy-content        # 关闭虚拟屏时把 App 移回主屏而非杀掉
scrcpy --new-display --no-vd-system-decorations     # 关掉虚拟屏系统装饰/默认桌面
scrcpy --display-ime-policy=local                   # 输入法显示在本地屏
```
- 虚拟显示**独立于主屏**，退出时销毁；主屏可继续使用其它 App → **这正是 F2"单应用投屏且本地另用 App"**。
- 分辨率/DPI 运行时可变（`--new-display=WxH[/dpi]`），`--flex-display` 让虚拟屏随窗口尺寸变化 → **支撑 F1 的可调分辨率/DPI**。
- **局限**：一个 scrcpy 客户端实例对应一个被镜像的显示；scrcpy 自身不提供"多显示共用一套键鼠并在两屏间切焦点"的 UI（F3/F4 需自研）。
- **"平板本地同时用另一个 App"结论：可以**。虚拟屏里跑投屏 App，主屏照常操作。

### 1.3 可借鉴点
- 直接复用：`scrcpy-server`（虚拟屏创建 + MediaCodec 编码 + 输入注入 + 音频推流）+ 自研 PC 客户端 UI（分辨率/DPI/方向/帧率/音频输出都在客户端参数化）。
- 输入路由：控制协议 unit test 是唯一协议文档（`ControlMessage` / `DeviceMessage` 序列化），可在此扩展 "set active display / focus" 消息 → 实现 F3。
- F4 思路：同时开两个 scrcpy 会话（一个镜像主屏给本地、一个 `--new-display` 给 PC），在客户端侧做"共用一套键鼠 + 焦点切换"。

### 1.4 与我们的差距/风险
- 鼠标/键盘注入需要 **shell 权限**：要么用户开 USB 调试（体验差），要么走 Shizuku 授予 shell，或 root。→ 我们应内置 Shizuku 引导。
- 无 F3 悬浮窗焦点切换、无 F4 双屏统一输入，需要自研（估：F3 小-中；F4 中-大）。
- HyperOS 对隐藏 API / 虚拟显示的兼容性需实机验证（部分厂商 ROM 限制 `--new-display`）。

---

## 2. SecondScreen（farmerbb）—— 分辨率/DPI 强改参考

- 链接：https://github.com/farmerbb/SecondScreen
- 许可证：开源（见仓库 LICENSE，落地前核对；历史版本长期活跃）
- 定位：**不提供投屏本身**，只改"设备分辨率与 DPI 以适配外接屏"，需要 **root 或 adb shell**。

### 2.1 核心机制
- 通过反射调用隐藏 API：`android.view.IWindowManager#setForcedDisplaySize(Display.DEFAULT_DISPLAY, w, h)` 与 `setForcedDisplayDensity(...)`（等价于 `adb shell wm size WxH` / `wm density DENSITY`）——**直接改"主显示"的分辨率/密度**，不是新建虚拟屏。
- 因此：它是"让镜像到外接屏的画面比例正确"，会同时改变平板本机 UI 的密度/尺寸。

### 2.2 可借鉴 / 差距
- 借鉴：`wm size` / `wm density` / `setForcedDisplaySize` 这套**运行时改分辨率/DPI**的做法，正是 F1"可调分辨率/DPI"的最小实现；也可用于虚拟屏默认参数。
- 差距：SecondScreen 只改主屏参数、不做虚拟显示、不做单应用、不做输入路由。与 F2/F3/F4 无关，只能作为 F1 的一个工具函数参考。
- 风险：改主屏 density 会影响平板 UI 可用性 → 我们应优先改**虚拟显示**的 dpi（scrcpy 原生支持 `--new-display=WxH/dpi`），而不是动主屏。

---

## 3. connect-screen（屏易连，taowen）+ Extend + PYLPlus —— 最贴近的完整参照

- 上游：https://gitee.com/connect-screen/connect-screen （GitHub 镜像 https://github.com/skjanyou/connect-screen）；官网手册 https://github.com/taowen/connect-screen.com
- 衍生：https://github.com/strongfive0528/PYLPlus （加虚拟手柄，**GPL-3.0**）
- 本地已有参照：**jqssun/android-display-extend（Extend）**——同类思路：借助 scrcpy 3.x `--new-display` 把"扩展屏"投到 PC。
- 许可证：**GPL-3.0**（上游与衍生均为 GPL-3.0）

### 3.1 核心机制（来自 PYLPlus README，信息量最大）
- **双模块**：`app-mirror`（投屏/串流）+ `app-extend`（扩展屏，双屏异显）。
- **有线直连**：USB 或 **DisplayLink 扩展坞**输出；当系统未开放桌面模式时，**借助 Shizuku/隐藏 API 提权实现双屏异显**。
- **无线**：内置 **GameStream / Moonlight 兼容服务端**（基于 `moonlight-common-c`），PC 用 Moonlight 客户端即可连接 → 反向输入。
- **输入转发**：客户端键鼠/手柄转发到本机；**虚拟手柄**通过 Shizuku 访问 `/dev/uinput` 创建 Xbox 风格设备（参考 GKME）。
- **音频**：`REMOTE_SUBMIX`（需 Shizuku + Android 12+）或系统内录（麦克风权限）。
- **单应用投屏 / 悬浮返回键 / 触控板 / 熄屏 / 自动旋转 / 分辨率 DPI 调整 / 缩放去黑边** 均具备。
- 依赖栈：`Shizuku`、`libsu`、`hiddenapibypass`（LSPosed，绕过隐藏 API 限制）、`moonlight-common-c`、MediaProjection、H264（`VideoCodec`）。

### 3.2 可借鉴点（对我们价值最高）
- **完整功能拼图范本**：有线 USB、虚拟屏单应用、Shizuku 提权、uinput 虚拟手柄、音频双路、Moonlight 兼容 —— 基本覆盖 F1/F2/F4 的"技术积木"。
- **"PC 作显示端"落地路径**：平板跑 Moonlight 兼容服务端 + PC 跑 Moonlight 客户端 = 成熟、低延迟、有线/无线皆可。
- **悬浮返回键**已有实现，可作为 F3 悬浮窗的技术雏形（把"返回"扩展成"切换输入焦点"）。

### 3.3 差距 / 风险
- **许可证 GPL-3.0**：代码级复用会要求我们整体 GPL-3.0 开源（与"开源免费"一致，但须接受 copyleft）。
- **F3 焦点切换**它只做了悬浮"返回键"，没有"键鼠焦点在主屏/被投 App 间切换"的完整逻辑 → 需自研输入路由。
- **F4 左右双屏共用键鼠**：它有"扩展屏"模式，但"主屏 + PC 扩展屏 + 一套键鼠自由穿屏"的统一输入管理仍需补。
- 只在中文、部分厂商 ROM 有桌面模式限制，HyperOS 兼容性待实测。

---

## 4. Deskreen 与 spacedesk —— "PC 作 host、设备作显示"的镜像思路

| 项目 | 链接 | 许可证 | 方向 | 核心机制 |
|---|---|---|---|---|
| **Deskreen** | https://github.com/pavlobu/deskreen | **MIT** | **PC→设备（PC 是 host）** | Electron + **WebRTC**：把电脑屏幕实时推给"任何有浏览器的设备"，设备浏览器即当副屏（只读显示，输入不回传） |
| **spacedesk** | https://www.spacedesk.net/ | **专有免费（闭源）** | PC→设备（Windows 虚拟显示器） | Windows 端驱动创建**虚拟显示器**，Android/iOS 客户端连接后作为扩展屏 |

- **对 Deskreen 的评价**：方向与"平板投屏到 PC"相反（它是 PC 投到平板）。但它的 **WebRTC + 浏览器客户端**是极低门槛的"显示端"方案——若我们要让"任意 PC 不装客户端也能看"，可在 PC 侧反向套用 WebRTC 收流；不过要双向控制（F3/F4）需另加输入通道。
- **spacedesk 的价值**：演示了"虚拟显示器驱动 + 轻客户端"的 PC-as-extension 模型（F4 右屏的目标形态），但**闭源不可复用**。
- 两者都**不支持** Android 作 host 把"单应用/虚拟屏"送到 PC，因此不能直接解决 F2。

---

## 5. Sunshine / Moonlight —— GameStream 系（PC 作 host 的低延迟串流）

- Sunshine：https://github.com/LizardByte/Sunshine ，**GPL-3.0**，C++；PC（Win/Linux/macOS/FreeBSD）作 host，抓桌面（Desktop Duplication / KMS），H264/HEVC/AV1 硬编，低延迟网络推流。
- Moonlight：https://github.com/moonlight-stream/moonlight-qt ，**GPL-3.0**，客户端解码显示。
- **对我们**：Sunshine/Moonlight 本身是"PC 投到客户端"，方向不符；**但其协议（GameStream）已被 connect-screen/PYLPlus 反向实现为"Android 作 host、Moonlight 作 client"**。所以"PC 作显示端"完全可走 **Moonlight 客户端**，这是成熟且低延迟的 F1/F4 落地路线。
- 风险：Moonlight 协议面向游戏，需要实现 host 端（可借 moonlight-common-c），工作量集中在服务端；音频/输入映射需适配。

---

## 6. Waydroid / Genymotion / DeX / Ready For / AOSP desktop mode

| 方案 | 链接 | 许可证 | 机制 | 与我们的关系 |
|---|---|---|---|---|
| **Waydroid** | https://waydroid.bible / github.com/waydroid | GPL-3.0 | LXC 容器在 **Linux PC 上跑完整 Android**，直接用宿主硬件 | **方向相反**（PC 里跑 Android），不用于扩展平板屏；仅作"PC 侧运行 Android App"的另一路线 |
| **Genymotion** | https://www.genymotion.com/ | **商业闭源**（桌面 Android 模拟器） | x86 Android 模拟器（VirtualBox/QEMU 系） | 无关，仅开发测试可用 |
| **Samsung DeX** | 三星专有 | 闭源 | USB-C **DP Alt-Mode**（或无线 Miracast）输出外接显示 + One UI 桌面窗口（任务栏/多窗口） | 不可复用，但是 **UX 目标范本**：桌面模式 + freeform 多窗口 + 键鼠 |
| **Motorola Ready For** | 摩托专有 | 闭源 | 同 DeX 思路：DP Alt-Mode / 无线，桌面化 UI | 同上，UX 参考 |
| **AOSP Desktop Mode** | AOSP 13+ | Apache-2.0 | 开发者选项 "Force desktop mode" / freeform 多窗口 + 副屏桌面：`settings put global force_desktop_mode_on_external_displays 1`、`enable_freeform_support` 等 | **可借力**：若 HyperOS 暴露这些开关，可让"外接屏=桌面窗口"，减少自研；但小米大概率裁剪，需实测 |

- 关键：DeX/Ready For 证明了"外接屏桌面化 + 多窗口 + 键鼠"是产品级形态；AOSP desktop mode 提供了**系统级**桌面模式能力（freeform + 副屏），若能开启可大幅降低 F4 的实现难度。
- 风险：HyperOS 很可能禁用/裁剪 `force_desktop_mode` 与 freeform，需 root/Shizuku 才能开启；且不同 ROM 行为差异大。

---

## 7. 功能覆盖矩阵（✓ 原生支持 / △ 需改造 / ✗ 不支持）

| 项目 | 许可 | F1 有线投屏+参数 | F2 虚拟屏/单应用+本地另用 | F3 键鼠焦点切换 | F4 双屏共用键鼠 | 复用价值 |
|---|---|---|---|---|---|---|
| **scrcpy 3.x/4.0** | Apache-2.0 | ✓（分辨率/DPI/帧率/音频全可调） | ✓（`--new-display`+`--start-app`，主屏独立） | △（需自研悬浮窗+displayId 路由） | △（多会话+输入改造） | **★★★★★ 首选底座** |
| **SecondScreen** | 开源(核LICENSE) | △（仅改主屏 size/dpi） | ✗ | ✗ | ✗ | ★★☆（F1 工具函数） |
| **connect-screen/PYLPlus** | GPL-3.0 | ✓（USB/DisplayLink/无线） | ✓（单应用+扩展屏） | △（有悬浮返回键，无焦点切换） | △（有扩展屏，缺统一键鼠） | **★★★★★ 完整参照** |
| **Extend(jqssun)** | 参照仓库 | ✓（scrcpy 扩展屏） | ✓（单应用） | △ | △ | ★★★★ |
| **Deskreen** | MIT | ✗（方向相反） | ✗ | ✗ | ✗ | ★★（WebRTC 显示端思路） |
| **spacedesk** | 专有 | ✗（方向相反） | ✗ | ✗ | ✗ | ★（虚拟显示驱动概念） |
| **Sunshine/Moonlight** | GPL-3.0 | △（需 Android host） | ✗ | ✗ | △ | ★★★（PC 显示端 + 低延迟协议） |
| **Waydroid** | GPL-3.0 | ✗（反向） | ✗ | ✗ | ✗ | ✗ |
| **DeX / Ready For** | 专有 | — | — | — | — | UX 范本 |
| **AOSP desktop mode** | Apache-2.0 | △ | △ | — | △ | ★★★（系统级桌面模式可借力） |

---

## 8. 建议的复用路线（分层）

1. **底座选 scrcpy（Apache-2.0）**，直接获得 F1+F2：虚拟显示、单应用、分辨率/DPI/帧率/音频参数、跨平台 PC 客户端。自研 PC 端 UI 做参数面板。
2. **F3 在 scrcpy 控制协议上加"焦点/目标 display"消息** + 平板悬浮窗（可借 connect-screen 悬浮返回键代码，注意 GPL 传染）；输入注入用 `InputManager.injectInputEvent(displayId)`。
3. **F4 两种实现路线**：
   - A) **双 scrcpy 会话**：主屏→本地 + `--new-display`→PC，客户端侧统一键鼠并做焦点切换；
   - B) **Moonlight 兼容服务端**（借 moonlight-common-c / connect-screen 架构）+ PC 端 Moonlight，天然支持"PC 作显示 + 反向输入"。
4. **权限**：用户路径用 **Shizuku**（授予 shell）做隐藏 API / 虚拟屏 / uinput；root 作为进阶。内置 Shizuku 引导（connect-screen 有现成集成可参考）。
5. **桌面模式兜底**：检测并尝试开启 AOSP desktop mode（freeform + 副屏桌面），能开则直接白嫖系统级多窗口/键鼠。
6. **许可策略**：scrcpy(Apache) 可宽松复用；connect-screen/PYLPlus/Moonlight(GPL-3.0) 若复用代码，项目整体须 **GPL-3.0 开源**——与"开源免费"目标一致，建议项目统一采用 GPL-3.0 以兼容全部上游。

### 主要风险清单
- HyperOS 对隐藏 API / 虚拟显示 / freeform 的限制（需实机验证 `--new-display`、`wm`、`force_desktop_mode`）。
- 输入注入权限（shell/root/Shizuku）的授予体验与稳定性。
- F3/F4 无现成开源实现，需自研输入路由，工作量最大。
- GPL-3.0 传染性对许可证选择的约束。

---

## 9. 参考链接汇总
- scrcpy 虚拟显示：https://github.com/Genymobile/scrcpy/blob/master/doc/virtual-display.md
- scrcpy 开发/协议：https://github.com/Genymobile/scrcpy/blob/master/doc/develop.md
- scrcpy OTG/HID：https://github.com/Genymobile/scrcpy/blob/master/doc/otg.md
- SecondScreen：https://github.com/farmerbb/SecondScreen
- connect-screen（gitee）：https://gitee.com/connect-screen/connect-screen
- connect-screen 官网手册：https://github.com/taowen/connect-screen.com ｜ https://connect-screen.com/
- PYLPlus（功能最全衍生）：https://github.com/strongfive0528/PYLPlus
- Deskreen：https://github.com/pavlobu/deskreen
- spacedesk：https://www.spacedesk.net/
- Sunshine：https://github.com/LizardByte/Sunshine ；Moonlight：https://github.com/moonlight-stream/moonlight-qt
- Waydroid：https://waydroid.bible
- `wm` 源码（size/density 命令）：https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/cmds/wm/src/com/android/commands/wm/Wm.java
- DisplayManager / createVirtualDisplay 内部分析：https://konata.github.io/posts/android-screen-cast-issues/
