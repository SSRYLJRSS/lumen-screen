# Changelog

Lumen（流明）· 开源 Android（HyperOS）有线投屏 / 扩展显示 App · GPL-3.0

## [v0.22.0] - 2026-12-04
### Fixed（机型通用性）
- 显示类型判定按 AOSP 常量修正：`TYPE_EXTERNAL=2 / TYPE_WIFI=3 / TYPE_OVERLAY=4 / TYPE_VIRTUAL=5`（原误把 `type==4` 当虚拟）；外接屏选择改为**类型优先**（getType 反射→dumpsys 兜底→未知不误选），并统一到 `DisplayRepository.findExternal/pickExternal` 单一来源。
- 包名不再硬编码（`pm grant` 取 `ctx.getPackageName()`），改名/换 flavor 不再失效。
- 调试入口（`diag`）仅 debug 可触发；文案去除"小米平板""固定 60Hz/2560×1440"等单机假设，改为实测/中性。
- 新增纯 JVM 单测 `DisplayClassifierTest` / `DumpsysParser.parseType`。
### Build
- versionCode 22 / 0.22.0。

## [v0.21.0] - 2026-12-01
### Changed
- 2 底栏布局重构：投屏 / 设置分页，模式驱动内容，新增 `CastPage` 与顶部模式下拉。

## [v0.20.0] - 2026-11-28
### Changed
- 无线投屏入口改用系统 Cast 屏幕选择（P2 R1）。

## [v0.19.0] - 2026-11-06
### Changed
- 分辨率：列出 `getSupportedModes()` **全部模式**（不再只 3 档、不再隐藏），标注 modeId 与当前项；点即实测，8 秒回滚，能否切换以实际为准。
- 新增「自定义分辨率」：直接输入宽×高任意数值应用。
- DPI：120–640 滑动条 + 数字输入框，任意值可应用（替代 4 个固定档）。
### Build
- versionCode 19 / 0.19.0-m1。

## [v0.18.0] - 2026-11-06
### Fixed
- F1 分辨率/刷新率/DPI 真正生效：HyperOS 上 root/shell `wm -d` 与 `setUserPreferredDisplayMode` 都不生效（Extend 同样问题）→ 改为一次性授予 App 自身 `WRITE_SECURE_SETTINGS`，再由 App 进程内 IWindowManager 修改（MoniTune 技术）。
- 每次显示参数操作以 Toast 回显结果串，便于定位失败原因。
### Added
- `core/display/WindowManagerBridge.java`、`core/shizuku/Permissions.java`。

## [v0.17.0] - 2026-11-06
### Fixed
- F1 分辨率 / 刷新率 / DPI 在 HyperOS 外接屏不生效：改用 Shizuku `IWindowManager`（setForcedDisplaySize / setForcedDisplayDensityForUser / freeze/thawDisplayRotation）与 `IDisplayManager.setUserPreferredDisplayMode`。
- 分辨率改为按「显示模式」切换（4K@30 / 2K@60 / 1080p@120），修复 Mode 构造签名错误导致静默失败。

## [v0.16.0] - 2026-11-06
### Fixed
- 悬浮球「切换回平板」无效（提示成功但键鼠没回来）：`restoreAll(context)` 改为显式把外接设备重新关联到内屏 uniqueId（HyperOS 上仅移除关联不足以复位）。
- 悬浮球方向判定：新增 `InputRouter.isOnExternal()`，按 `dumpsys input` 实际关联决定绑定/收回，避免内部状态过期导致点错方向。
### Changed
- 长按复位不再受内部 bound 标记限制，始终执行收回平板。

## [v0.15.0] - 2026-11-06
### Fixed
- F3 悬浮球点击失效：触摸判定阈值由 8px 改为 `ViewConfiguration.scaledTouchSlop`；`extId` 缺失时动态解析外接屏；补 `performClick`。
- 键鼠被绑到虚拟屏「受管理的虚拟显示器」(displayId=14) 导致无法操作：`DisplayRepository` 反射读 `Display.getType()` 正确区分 `TYPE_VIRTUAL`（概览隐藏、不作绑定目标）与 `TYPE_EXTERNAL`。
### Added
- F1 分辨率改为「显示模式选择」：按 `getSupportedModes()` 列 4K@30 / 2K@60 / 1080p@120，经 Shizuku `setUserPreferredDisplayMode` 切换，8 秒回滚。
### Known limits
- 外接屏 4K 最高 30Hz（DP 链路上限，无 4K@60 模式）；要 60Hz 只能 2K。

## [v0.13.0] - 2026-11-06
### Added
- `core/util/DumpsysParser`：纯函数从 `dumpsys display` 解析 `displayId → uniqueId` 与 `canHostTasks`（4 个单测）。
### Changed
- `InputRouter.uniqueIdOf`：隐藏 API `Display.getUniqueId()` 被 HyperOS 拦截时，回退到 root + `dumpsys display` 解析，显著提升 F3 键鼠切换在 HyperOS 上的可用性。
- 单元测试合计 9 个（DumpsysParser 4 + ModePicker 5）。

## [v0.12.0] - 2026-11-06
### Added
- F2「记住上次投的应用」：投过一次后顶部出现「重开「App名」」，一键把同一 App 再投到外接屏。
- 仓库 README（功能表 / 状态 / 构建 / 文档导航）；《发布与仓库指南》。
### Tests
- `ModePickerTest` 增至 5 个用例（含 null/畸形行、刷新率与尺寸边界）。

## [v0.11.0] - 2026-11-06
### Added
- F3 安全网：`InputRouter` 在外接屏 `uniqueId` 不可得时拒绝绑定（不再绑空串，避免光标消失/黑屏）。
- 悬浮球「长按 650ms = 恢复键鼠→平板」，作为卡屏一键救回。
- 状态区「输入设备(F3)」列出外接输入设备（name | descriptor | id），便于确认蓝牙/有线鼠标被识别。
### Engineering
- 单元测试 `ModePickerTest`（3 用例，全通过）。
- 仓库自带 Gradle Wrapper（`cd lumen && ./gradlew.bat :app:assembleDebug` 直接构建）。
- GitHub Actions CI（`.github/workflows/android.yml`）。
### Build
- 三模块：`:app`（Kotlin + Jetpack Compose/Material3）/ `:core`（纯 Java 平台层）/ `:hidden-api-stub`。
- AGP 9.4.1 · 内置 Kotlin 2.2.10 · JDK 21 · compile/targetSdk 37 · minSdk 29。
- 签名发布包 `Lumen-v0.11.0-release.apk`（apksigner V2 + zipalign 校验通过）。

## [v0.10.0] - 2026-11-06
- 应用图标 / 名称 Lumen（自适应图标，暗色 #0B0C0E + 主色 #6C8CFF）。
- 全部源文件加 GPL-3.0 SPDX 许可证头；新增《使用说明》与 `.gitignore`。
- release 签名通道（`-PlumenStorePassword/-PlumenKeyPassword/-PlumenKeyAlias`，密码不落库）。

## [v0.9.0-m1]
- F1 音频：输出设备列表 + 「音频→外接 / →平板 / 声音设置」（能力坦诚，可靠档=跟随系统默认）。
- 诊断增强：`Diag.bundle()` 含 display / input / audio 三段。

## [v0.8.0-m1]
- F1 镜像模式：`MediaProjection → 外接屏 Presentation`（AUTO_MIRROR）。

## [v0.7.0-m1]
- 旋转 8 秒自动回滚；应用内诊断（G3 取证）。

## [v0.6.0-m1]
- F3 悬浮球点击 = 键鼠焦点在「平板 ↔ 外接屏」间切换。

## [v0.5.0-m1]
- 接入 Shizuku（授权 + `ShizukuProvider`）；「键鼠→屏 / 键鼠→平板 / 授权 Shizuku」按钮。

## [v0.4.0-m1]
- F1 音频设备列表；分辨率/DPI 8 秒自动回滚。

## [v0.3.0-m1]
- F1 刷新率档位（读 `Display.getSupportedModes()`）；悬浮球入口。

## [v0.2.0-m1]
- F1 分辨率 / DPI / 旋转参数（root `wm`）。

## [v0.1.0-m0]
- M0 骨架：三模块工程、屏幕枚举、root 检测、F2 单应用投到外接屏。

