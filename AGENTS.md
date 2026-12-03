# AGENTS.md · Lumen（流明）

> 给编码 Agent 的**常驻约束**。全仓库唯一必读文件。详细流程与模板见 [`docs/AI协作开发规范.md`](docs/AI协作开发规范.md)；需求见 [`docs/PRD.md`](docs/PRD.md)；架构见 [`docs/技术架构设计.md`](docs/技术架构设计.md)。**本文与规范冲突时以规范为准。**

## 1. 项目一句话

开源 Android 应用：小米平板（HyperOS 4+）经 **USB-C DP Alt Mode → 扩展坞 → HDMI 显示器**做有线投屏。功能 **F1** 显示参数（分辨率/DPI/刷新/方向/音频）· **F2** 单应用投到外接屏且平板主屏独立 · **F3** 悬浮窗一键切换键鼠焦点。技术栈：Kotlin + Compose(Material3)、**v1 三模块 Gradle**、MVVM + StateFlow + Coroutines、**手写 DI 起步（Hilt 待 G2 门槛）**，**vendored** `android-display-extend` 的 Java 系统层（Shizuku / hidden-API / AIDL），**非 in-place fork**。**许可证 GPL-3.0**。决策见 `docs/adr/`。

## 2. 仓库布局与模块边界

**可构建工程在 `lumen/`（自带 gradlew，三模块 `:app` / `:core` / `:hidden-api-stub`）**；上游参考实现 `android-display-extend`、`android-display-mirror`、`lumen-demo` 已归档到 `reference/`（只读）。构建命令在 `lumen/` 下执行。

```
lumen/
├── app/                     # :app  Compose 外壳：MainActivity、Navigation、AppContainer(手写DI)、权限引导
├── core/                    # :core 单一模块（内部按包分层，逻辑边界保留）
│     shizuku/ display/ input/ overlay/ model/ data/   # 平台层纯 Java + 适配 Kotlin
├── hidden-api-stub/         # :hidden-api-stub  AIDL/hidden 桩（compileOnly）
└── docs/                    # 事实源：PRD/TAD/ADR/调研/评审/计划/规范
```

- **代码来源（ADR-0002）**：vendored Extend 的 `shizuku/display/input/overlay` + `hidden-api-stub` 到 `:core`（改包名 `dev.lumen.*`），**不做 in-place fork**；`upstream` remote 只读。
- **v1 三模块（ADR-0003）**：`:app` / `:core` / `:hidden-api-stub`，逻辑包边界以目录保留，规模上来再拆。
- **平台层纯 Java（ADR-0004）**：`shizuku/display/input/overlay` 不引入 Kotlin/Compose 插件。

- **只改任务卡 write scope 内的文件**；跨模块改动先改任务卡并取得 Lead 确认。
- 默认**不改**：`hidden-api-stub/**`、`**/*.aidl`、`LICENSE`、`.github/workflows/**`、`gradle/libs.versions.toml`。

## 3. 构建与测试命令（真实可跑）

```bash
# 在 lumen/ 下执行（Windows 用 ./gradlew.bat）
./gradlew assembleDebug                 # 编译 debug APK
./gradlew :app:assembleDebug            # 单模块
./gradlew testDebugUnitTest             # 单元测试
./gradlew connectedDebugAndroidTest     # 仪器测试（需真机）
./gradlew lint                          # Android Lint
./gradlew assembleRelease bundleRelease # 发布（CI 用，需签名）
```

工具链：Gradle wrapper **9.8.1**、AGP **9.4.1**、JDK **21**（`java -version` 应为 21.0.x）、Android SDK `C:\Users\33887\AppData\Local\Android\Sdk`（platforms android-34/37，build-tools 36/37）。编译 `compileSdk/targetSdk 37`、**`minSdk 29`（ADR-0008）**；关键依赖 `shizuku 13.1.5`、`refine 4.4.0`、`hiddenapibypass 6.1`（统一在 `gradle/libs.versions.toml`）。
**不得擅自升级** AGP/Gradle/Kotlin/SDK/依赖版本（需专门任务 + ADR）。

## 4. 必须遵守

- **规格先于实现**：开工先读任务卡 + 对应 PRD/TAD 章节；未读不写。
- **提交规范**：Conventional Commits，scope 用逻辑包名（`core-display`、`core-input`、`app`…，见 TAD §3）。
- **代码风格**：Kotlin official；`spotlessCheck` + `detekt` 无新增告警；禁止通配符 import、`System.out`、主线程阻塞、无编号 `TODO`、硬编码界面字符串、`GlobalScope`。
- **AIDL 契约**：`IUserService.aidl` 事务号（destroy=16777114, exit=1, fetchLogs=2, dumpInput=3, setScreenPower=4, startListenVolumeKey=5, stopListenVolumeKey=6）**冻结**，只可在末尾追加新方法；参数方向 in/out/inout 显式写。
- **hidden 桩**：改动必须附证据（dumpsys/javap/logcat 行号/AOSP 链接），并在文件头注明目标 SDK。
- **GPL-3.0**：新增文件保留/添加许可证头；不得移除上游版权声明。
- **安全网**：涉及输入/显示的系统调用，异常与断连路径必须有 `restoreExternalInputToDefault()` 类复位，防"指针消失/黑屏"。
- **防砖**：改分辨率/DPI 必须走"8 秒确认 + 超时自动回滚"，不得去掉。

## 5. 禁止事项（红线）

1. 不改 AIDL 事务号、不删/重排 AIDL 方法。
2. 不提交 `local.properties`、`*.keystore`、`*.jks`、任何密码/token。
3. 不移除/篡改 GPL-3.0 许可证头与上游声明。
4. 不改 CI 绕过失败（删测试、`continue-on-error`、关 lint）。
5. **不伪造测试通过**：不 mock 掉真实断言、不删/跳过测试、不把失败用例改期望值迎合实现。
6. 不声称"已真机验证"却无 logcat/截图证据。
7. 不在功能 PR 内夹带大范围无关重构。
8. 不臆造 hidden-API/系统调用（须对照 `hidden-api-stub/` 或 `docs/research/*` 证据）。

## 6. 完成证据要求（每次交付必附）

- [ ] 构建：`./gradlew <module>:assembleDebug` 命令 + 末尾输出。
- [ ] 测试：相关测试命令 + 通过/失败计数；失败如实报告。
- [ ] 系统层改动：真机 **logcat 片段（含关键调用行）或截图**。
- [ ] 变更：PR diff 摘要 + 文件清单（确认在 write scope 内）。
- [ ] 风格：`spotlessCheck` + `detekt` 结果。

任一项无法提供 → 明确写"未验证 + 原因"，不得用"应该没问题"替代。

## 7. 关键技术与坑（避免幻觉）

- 显示源与模式（2026-12-03 由 ADR-0011 修订 ADR-0001）：外接屏 displayId **动态枚举、因机/因模式而异**，禁止硬编码 1 或 2。**canHostTasks 取决于系统『镜像/扩展(桌面)模式』**：镜像模式实测 false（2026-12-03），扩展模式历史实测 true（G1 2026-11-06）。cannot host tasks 会连 uid=0 一起拒，属 display 属性而非权限。虚拟屏承载独立 Activity：**投影(MediaProjection)虚拟屏实测 canHostTasks=false（E2）**；而 **Shizuku(com.android.shell) 以 config 版 createVirtualDisplay + `TRUSTED|OWN_DISPLAY_GROUP|ALWAYS_UNLOCKED|TOUCH_FEEDBACK_DISABLED` flags 创建的『非投影』虚拟屏实测 canHostTasks=true（display 15，uniqueId `virtual:com.android.shell,0,lumen-trusted,8`，2026-12-03 真机，无需 root）；并可用 root `am start --display N` 将应用托管至该屏（display 17 / Settings 实测，2026-12-03）；再经 Presentation+全屏 SurfaceView 按外接屏分辨率(2560×1440)建 VD 可将其**全屏呈现到外接显示器**（ExtendService，平板独立，2026-12-03 实测）。见 docs/tasks/T1-trusted-virtual-display.md。所有结论须附 E1–E4 证据，详见 docs/adr/ADR-0011。
- **自建虚拟屏（路线 C，2026-12-03 真机已验证）**：App 经 MediaProjection 自建 `lumen-canvas` 虚拟屏（分辨率/DPI 可调，实测 2560×1440、1920×1080、dpi 240 均生效），经 Presentation 呈现到外接屏；镜像模式 canHostTasks=false 下可用。刷新率经 `setPreferredMode`（虚拟屏）与 `cmd display set-user-preferred-display-mode`（物理外接屏）均**假成功**（active 仍 60Hz，见 docs/research/刷新率可调性实证.md）。物理外接屏模式/DPI 系统锁定不可改（已回读校验、消除假成功）。App 自身有 root（Magisk 授权；adb shell 的 su 仍被拒）。详见 docs/tasks/F5-virtual-canvas-mirror.md。
- **前置闸门**：G1 硬件真相（扩展坞须 DP Alt Mode，非 DisplayLink）/ G2 构建骨架 / G3 真机行为，未过不得进 feature（ADR-0010）。
- F2 经 Shizuku 用 `IActivityTaskManager.startActivity(ActivityOptions.setLaunchDisplayId(1))`。
- F3 键鼠绑定用 `IInputManager.addUniqueIdAssociationByDescriptor`，失败退 `addPortAssociation`。
- Shizuku 授权流用 Extend 的 `Job / YieldException` 状态机，勿一次性重写。
- 详细 API 清单见 `docs/技术架构设计.md` §9；开发步骤与任务卡见 `docs/开发计划与任务拆分.md`。

- 真机联调：经 皎月连 natpierce P2P 的无线 adb（ip:port 以实际为准）可远程安装/截图/抓 logcat；系统层改动必须附真机 logcat 或截图证据，禁止空口称验证。

## 8. 不确定时

规格缺失 / 契约冲突 / 需越权 → **停手**，在交付说明写"卡点 + 选项 + 建议"，交 Lead 裁决；**不猜、不扩大权限、不改环境**。

---
_详细流程、任务卡/ADR/PR/DoD 模板、测试矩阵、上下文工程见 `docs/AI协作开发规范.md`。_
