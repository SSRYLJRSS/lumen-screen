# AI / Agent 辅助开发规范（前期文档与约束体系）

> 项目：**Lumen（流明）**（包名 `dev.lumen.screen`；PRD 早期文档曾用名 XiaomiCast，已废弃）
> 定位：为小米平板（HyperOS 4+，USB-C DP Alt Mode → 扩展坞 → HDMI 显示器）提供开源「有线投屏 / 单应用投屏 / 键鼠焦点切换」工具
> 技术栈：Kotlin + Jetpack Compose(Material3) / **v1 三模块 Gradle**（`app` / `core` / `hidden-api-stub`）/ MVVM + Repository + StateFlow + Coroutines / **手写 DI 起步（Hilt 设 G2 门槛，见 ADR-0005）** / **vendored** `android-display-extend` 的 Java 系统层（Shizuku / hidden-API / AIDL）
> 许可证：**GPL-3.0**（Fork 自 `jqssun/android-display-extend`，代码级复用具有传染性）
> 文档版本：v1.0　|　适用阶段：M0 之后，从 M1 工程骨架起全程强制
> 关联文档：[`PRD.md`](PRD.md)、[`技术架构设计.md`](技术架构设计.md)、[`00-调研总报告.md`](00-调研总报告.md)、[`research/*.md`](research/)

---

## 0. 这份文档解决什么问题

当开发主要由 AI/Agent 承担时，**生成代码的边际成本趋近于零，而"判断代码是否正确"成为最贵、最晚、最难撤销的一步**。本规范的核心命题是：

> 把"验证"前移到一个更便宜、可复现的代理物上 —— **规格（spec）**。规格是事实源，代码是规格的实现；Agent 从文件而不是从聊天里获取上下文。

为此，本规范定义：文档体系与产出顺序、接口契约先行、任务卡与验收模板、测试矩阵、提交/分支/风格约定、给 Agent 的边界与证据要求、评审门禁、以及上下文工程方法。**所有条目都必须能落到本项目的真实模块、文件路径和命令上，不接受空泛口号。**

适用读者：Team Lead（评审/裁决）、每个编码 Agent（执行）、贡献者（外部 PR）。

---

## 1. 单一事实源（SSOT）与文档地图

### 1.1 原则

1. **仓库是事实源，聊天不是。** 任何只在会话里说过、没落进仓库文档的决定，都视为未决定。
2. **一份事实只在一处维护。** 文档之间用链接引用，不复制正文。发现重复即视为缺陷，需收敛。
3. **规格先于实现。** 未通过评审的规格不得进入编码；编码过程中发现规格不足，先改规格再改代码。
4. **文档与代码同权。** 改行为不改规格 = 未完成（见 §7 DoD）。

### 1.2 文档地图（谁的、回答什么）

| 文件 | 类型 | 回答的问题 | 不回答 | 负责人 | 冻结时机 |
|---|---|---|---|---|---|
| `docs/00-调研总报告.md` | 调研摘要 | 可行性、硬限制、外部项目选型 | 具体需求/接口 | Lead | 已冻结 |
| `docs/research/*.md` | 证据库 | 带 logcat 行号/源码位置的一手证据 | 结论取舍 | 调研 Agent | 追加式，不改历史 |
| `docs/PRD.md` | **产品需求** | 做什么、给谁、验收标准（F1/F2/F3）、非目标 | 怎么实现 | Lead | 里程碑评审后冻结 |
| `docs/技术架构设计.md` (TAD) | **技术方案** | 模块划分、分层、数据流、关键 API、里程碑 | 单次决策的权衡 | Lead + 架构 Agent | M1 前冻结主干 |
| `docs/adr/ADR-xxxx.md` | **架构决策** | 一个决策的背景、选项、取舍、后果 | 完整设计 | 决策提出者 | 决策当轮 |
| `docs/AI协作开发规范.md`（本文） | **协作契约** | 流程、模板、边界、门禁 | 产品/架构内容 | Lead | 全周期有效 |
| `AGENTS.md`（仓库根） | **Agent 常驻约束** | 命令、模块边界、红线、证据要求 | 详细规范（指向本文） | Lead | 全周期有效 |
| `docs/开发计划与任务拆分.md` 的任务卡（T-xxx / Fxx；明细按需抽到 `docs/tasks/Fxx-*.md`） | **任务卡** | 一个垂直切片的规格+验收+可改范围 | 跨任务设计 | 任务 Agent | 开工前 |
| `docs/adr/`、`docs/review/`、`docs/gates/` | 目录 | 决策 / 评审留痕 / 闸门证据 | — | — | — |

> 现有目录：`docs/adr/`（ADR）、`docs/review/`（评审留痕，单数）、`docs/gates/`（G1/G2/G3 证据，M0 由 T-001 创建）、`docs/tasks/`（按需，任务卡明细）。本文提供模板（附录 A–G）。

### 1.3 产出顺序（顺序不可倒置）

```
调研证据 research/*         （已具备）
      │
      ▼
PRD（需求+验收标准 F1/F2/F3）  ── 通过产品评审 ──▶ 冻结
      │
      ▼
TAD（模块/分层/数据流/关键 API）── 通过架构评审 ──▶ 主干冻结
      │            │
      │            └── 每个有争议/不可逆的取舍 ──▶ ADR（一决策一文档）
      ▼
接口契约（AIDL / 内部 Kotlin 接口 / hidden-api-stub 桩）── 先于实现写定
      │
      ▼
任务卡（垂直切片：规格 + 验收 + 可改范围 + 证据要求）
      │
      ▼
实现 + 测试 + 证据 ──▶ PR 过门禁（§13）──▶ 合入
```

**硬规则**：契约（AIDL/内部 API）未定，不得写实现；ADR 未记录的重大取舍，视为不存在。

---

## 2. Spec-Driven Development（规格驱动开发）

### 2.1 定义与分层

规格不是"需求文档"的同义词，而是**分层的、可判定的行为描述**。本项目采用四层规格：

| 层 | 载体 | 粒度 | 可判定性 | 例子 |
|---|---|---|---|---|
| L1 意图 | PRD | 功能级 | 靠验收标准 | "F1.2 分辨率可调，8 秒确认超时自动回滚" |
| L2 行为 | 任务卡 / TAD 数据流 | 用例级 | Given-When-Then | "Given 已选 1440p，When 8s 内未确认，Then 回滚到改前分辨率并 toast" |
| L3 契约 | AIDL / Kotlin interface / hidden 桩 | 接口级 | 编译 + 契约测试 | `IUserService.setScreenPower(int)` 事务号固定 |
| L4 实现 | Kotlin/Java 代码 | 类/函数 | 单元/仪器测试 | `ChangeResolution.java` |

**规格即事实源**：L1/L2/L3 是权威；L4 代码是它们的实现。代码与 L2/L3 冲突时，以**已评审的 L2/L3 为准**，改代码或走变更流程改规格，二选一，不允许"代码即事实"。

### 2.2 规格的生命周期（状态机）

```
draft ──review──▶ approved ──implement──▶ implemented ──deprecate──▶ deprecated
  ▲                    │
  └──── 打回/补充 ◀─────┘
```

- `draft`：任何人都可写，不得据此合并实现。
- `approved`：经 §13 对应评审者签字（PRD→产品评审；TAD→架构评审；ADR→Lead 裁定）。
- `implemented`：DoD 全部满足且有证据。
- `deprecated`：被新规格取代，需写 `Superseded-by:` 链接，**不删历史**。

### 2.3 反模式（明确禁止）

- ❌ **聊天即规格**：只在会话里对齐、没写进 `docs/`。
- ❌ **规格-代码漂移**：代码改了行为，规格没动，且无 ADR。
- ❌ **大而全规格**：一个任务卡横跨 F1+F2+F3，无法独立验收。
- ❌ **伪造可判定性**：验收标准写成"运行正常""体验良好"——必须可观测、可复现。

---

## 3. PRD ↔ TAD ↔ ADR 的职责边界

### 3.1 三者边界（一表定死）

| 维度 | PRD | TAD | ADR |
|---|---|---|---|
| 关注 | **What & Why & 验收** | **How（系统级）** | **Why this how（单点决策）** |
| 范围 | 产品/用户/功能/非功能 | 全系统架构 | 一个不可逆或高争议取舍 |
| 变更成本 | 高（影响范围大） | 中 | 低（增量） |
| 更新频率 | 里程碑 | 里程碑为主 | 每遇决策即写 |
| 失败信号 | 验收标准缺失 | 模块边界模糊、循环依赖 | 决策无备选、无后果分析 |

### 3.2 边界判定口诀

- 能用"用户能不能感知"表述的 → **PRD**。
- 需要说"哪个模块、走什么数据流、用哪个 API" → **TAD**。
- 出现"我们为什么选 A 不选 B，代价是什么" → **ADR**。

**本项目实例**（可直接对照）：
- "F2 单应用投屏到外接屏，平板主屏独立" → PRD §5。
- "F2 经 Shizuku 用 `IActivityTaskManager.startActivity(ActivityOptions.setLaunchDisplayId(1))`，任务隔离靠真实屏天然特性" → TAD §5.3。
- "虚拟屏 vs 真实外接屏主链路选择" → 应落成 `ADR-0001`（见附录 A 已填样例）。

### 3.3 PRD 必须含的验收标准（本项目最小集）

每个 F 编号必须有：**前置条件 / 操作 / 可观测结果 / 失败降级 / 目标机型**。示例（F1.2）见 PRD §5；任务卡直接继承，不得弱化。

---

## 4. AGENTS.md / CONTEXT 约定（给编码 Agent 的常驻上下文）

### 4.1 分层上下文模型

```
仓库根 AGENTS.md            ← 全仓库常驻：命令、模块边界、红线、证据要求（≤ 150 行，精炼）
  └─ <module>/AGENTS.md     ← 模块级补充：该模块的额外约定（可选，仅当模块有特殊性）
        └─ 任务卡（docs/开发计划与任务拆分.md 的 T-xxx，或 docs/tasks/Fxx-*.md）← 任务级 brief：本任务规格 + 可改范围 + 验收
```

- **仓库根 AGENTS.md** 是唯一"必读"常驻文件；内容见仓库根 [`AGENTS.md`](../AGENTS.md)。
- **模块级 AGENTS.md** 仅在与根约束冲突或需补充时创建（如 `:core` 的 `shizuku` 逻辑包需说明 AIDL 事务号纪律、`:hidden-api-stub` 需说明桩必须匹配目标 SDK level）。
- **CONTEXT/任务卡**：一次性上下文包，开工前由 Lead 生成，含"读哪些文件、按什么顺序、边界在哪"。

### 4.2 AGENTS.md 写作规则（来自社区最佳实践，结合本项目）

1. **小而验证过**：只写"代码本身看不出来的东西"——命令、边界、约定、坑。不要复述 linter 能查的规则。
2. **随证据增长**：先写构建/测试/2–3 条最常被违反的约定，实测有效再加。
3. **不自动生成后就撒手**：每条命令都要真跑过一遍，失败即删。
4. **指向而非复制**：AGENTS.md 链接到本文与 PRD/TAD，不复制其正文（避免漂移）。
5. **可执行**：命令用真实路径/真实任务名（如 `./gradlew :app:assembleDebug`），不写 `make build` 这类本仓库不存在的入口。

---

## 5. 接口契约先行（AIDL / 内部 API / hidden-API）

> 本项目最脆弱的地方全在系统层契约：AIDL 事务号、hidden-API 桩、Shizuku 授权流。**契约先写、事务号冻结、变更加 ADR**。

### 5.1 AIDL 契约纪律（强制）

本项目现有 AIDL：
- `app/src/main/aidl/io/github/jqssun/displayextend/shizuku/IUserService.aidl`（Shizuku 用户服务）
- `hidden-api-stub/src/main/aidl/android/.../*.aidl`（系统服务桩：`ActivityManager`、`IActivityManager`、`IActivityTaskManager`、`IDisplayManager`、`IWindowManager`、`IInputManager`、`IIntentReceiver` 等）

规则：

1. **事务号（`= N`）一旦发布即冻结**。`IUserService.aidl` 中 `destroy()=16777114 / exit()=1 / fetchLogs=2 / dumpInput=3 / setScreenPower=4 / startListenVolumeKey=5 / stopListenVolumeKey=6` **不得重排、不得复用、不得删除**；新增方法只在末尾追加新号。删改会导致旧客户端/旧 Shizuku server 崩溃。
2. **参数方向必须显式**：`in` / `out` / `inout` 写全，禁止依赖默认值造成语义歧义。
3. **`oneway` 谨慎**：仅用于无需返回值且可丢的通知类方法；有返回值/需保证顺序的不得 `oneway`。
4. **跨模块边界即契约**：`:core` 内 `shizuku` / `display` / `input` 逻辑包对外暴露的 Java 类，其 public 方法签名等同 API，改动需评估调用方（`:app` 内 feature 包）。
5. **契约变更必须走**：`docs/adr/` 记录 → 更新 AIDL → 双方模块编译通过 → 契约测试（§8.4）→ PR 门禁勾选。

### 5.2 内部 Kotlin 接口契约（新增层）

TAD §3 规定在 Kotlin 侧用 interface 抽象 Java 平台层。**接口先写、实现后补**：

```kotlin
// core/src/main/kotlin/dev/lumen/core/display/DisplayController.kt —— 契约先行
package dev.lumen.core.display

import kotlinx.coroutines.flow.Flow

/** 外接屏参数控制器。线程：所有 suspend 方法在主线程调度器外执行，结果经 Flow 回到主线程。 */
interface DisplayController {
    /** 观察所有 display（含 external）。立即发射当前快照，之后随 DisplayListener 热插拔更新。 */
    fun observeDisplays(): Flow<List<DisplayInfo>>

    /** 应用分辨率。失败必须抛 [DisplayConfigException]，**不得**静默成功后由 UI 兜底。 */
    @Throws(DisplayConfigException::class)
    suspend fun applyResolution(displayId: Int, width: Int, height: Int, densityDpi: Int)

    /** 应用刷新率。modeId 非法或硬件不支持时抛异常，由调用方展示可选档位。 */
    @Throws(DisplayConfigException::class)
    suspend fun applyRefreshRate(displayId: Int, modeId: Int)
}
```

约定：
- 每个公开方法写明**线程/调度、失败语义、幂等性**。
- 平台错误统一映射为项目自定义异常，禁止把 `RemoteException`/`SecurityException` 裸抛到 UI 层。
- 契约接口不做实现细节泄漏（不出现 binder / hidden 类）。

### 5.3 hidden-api-stub 契约

- 桩（`hidden-api-stub/src/main/java/android/...`）必须与**目标 ROM/SDK 的真实签名一致**；每个桩文件头注明 `@see android-XX / 来源 ROM`。
- 修改桩 = 改契约。必须附**证据**：`dumpsys`/`javap`/logcat 行号或上游 AOSP 源码链接。
- `compileOnly` 依赖：桩只用于编译，不得打进 APK；不得把桩当运行时实现。
- 兼容多 SDK：用 `Build.VERSION.SDK_INT` 分支 + `@RequiresApi`，禁止全局假设某版本。

### 5.4 契约变更检查清单（复制到 PR）

```markdown
- [ ] AIDL 事务号未改动/未复用，仅末尾追加
- [ ] 参数方向 in/out/inout 显式
- [ ] 内部 interface 写明线程/失败/幂等语义
- [ ] hidden 桩与目标 SDK 一致，附证据链接
- [ ] 调用方模块已同步编译通过
- [ ] 有 ADR 记录（若破坏性变更）
- [ ] 契约测试覆盖新增/变更方法
```

---

## 6. Definition of Done（DoD）

### 6.1 三层 DoD

**A. 任务级 DoD（缺一不可）**
1. 任务卡状态推到 `implemented`；PRD/TAD 若有偏差已回写或开 ADR。
2. 编译通过：`./gradlew assembleDebug`（目标模块）。
3. 测试通过：相关单元测试 + 相关仪器测试（能跑的部分），并给出命令与输出摘要。
4. 真机证据：涉及系统层/hidden-API 的改动，必须附真机 logcat 片段或截图（见 §7.4）。
5. 风格通过：`spotlessCheck` + `detekt`（§10）无新增告警。
6. 许可证头保持 GPL-3.0，新增文件带头注释。
7. 无密钥/密码/`local.properties`/`*.keystore` 进入提交。

**B. 里程碑 DoD**
- 对应 F 编号在目标机型上跑通 PRD §5 验收标准，稳定 ≥30 分钟无崩溃。
- 防砖回滚、热插拔、断连复位三类安全网均有真机记录。

**C. 发布 DoD**
- `./gradlew assembleRelease bundleRelease` 成功；CI（`.github/workflows/apk.yml`）绿。
- `CHANGELOG`/版本号更新；GPL 来源与修改声明齐全。

### 6.2 任务卡模板（复制用，放 `docs/tasks/Fxx-<slug>.md`；亦可直接填写 `docs/开发计划与任务拆分.md`）

```markdown
# 任务卡 F1.2 · 分辨率调整与防砖回滚

- 状态: draft | approved | implemented
- 归属: F1（PRD §5 F1.2）
- 垂直切片: 是（UI 滑杆/下拉 → ViewModel → usecase → DisplayController → ChangeResolution.java）
- 可改范围（write scope）:
  - app/.../feature/display/**（新增 UI/VM）
  - core/.../display/**（新增 applyResolution 封装，**不改** ChangeResolution.java 内部事务逻辑）
  - docs/tasks/F1.2-*.md
- 禁止触碰: hidden-api-stub/**、*.aidl、其他 feature 模块
- 依赖任务: F1.1 显示枚举
- 规格（L2 行为）:
  - Given 外接屏已连接且用户提交 2560x1600
  - When 8s 内用户点“保留”
  - Then 分辨率生效且持久化
  - When 8s 超时或用户点“回滚”
  - Then 恢复改前分辨率/DPI，toast 提示
- 验收标准（可观测）:
  1. logcat 含 `setForcedDisplaySize` 调用记录且 `wm size` 显示新值
  2. 超时回滚后 `wm size` 恢复原值
  3. 连续 10 次切换无崩溃、无指针丢失
- 必须提供的证据:
  - [ ] 构建命令 + 输出
  - [ ] 单测命令 + 输出（ResolutionRollbackTest）
  - [ ] 真机 logcat 片段（≥ 20 行含关键调用）
  - [ ] PR diff（仅 scope 内文件）
- 风险/降级: 目标屏不支持该分辨率 → 枚举支持档位后禁用非法项
```

---

## 7. 测试策略（单元 / 仪器 / 真机手测矩阵）

### 7.1 分层测试责任

| 层 | 工具 | 覆盖什么 | 运行环境 | 频率 |
|---|---|---|---|---|
| 单元 | JUnit4（`libs.junit`）+ Kotlin test | model/usecase/纯逻辑；Repository 用 fake 适配器 | JVM | 每次提交 |
| 仪器 | `androidx.test` + Espresso + Compose UI Test | UI 交互、ViewModel 绑定、Compose 状态 | 真机/模拟器 | 每日/PR |
| 契约 | JUnit + 反射/接口测试 | AIDL 事务号、interface 签名、hidden 桩存在性 | JVM | 每次改契约 |
| 真机手测 | 人工/脚本 + logcat | 系统层真实行为、HyperOS 适配、防砖/热插拔/长稳 | 目标平板 + 显示器 | 里程碑 |

### 7.2 命令

```bash
# 从可构建工程目录执行（当前在 android-display-extend/；迁移到仓库根后去掉前缀）
./gradlew assembleDebug                 # 编译
./gradlew testDebugUnitTest             # 单元测试
./gradlew connectedDebugAndroidTest     # 仪器测试（需连真机/模拟器）
./gradlew :core:testDebugUnitTest      # 单模块单元测试
./gradlew lint                          # Android Lint
```

### 7.3 真机手测矩阵（必填表，随里程碑更新）

| 维度 | 取值 | 说明 |
|---|---|---|
| 设备 | 小米平板 6 / 6 Pro / 6S Pro | 至少 2 台覆盖 |
| ROM | HyperOS 4.x 具体版本号 | 记录到 logcat 头 |
| 接线 | USB-C 直转 HDMI/DP、经扩展坞（含 USB 键鼠口） | 两条都测 |
| 权限档 | 无 Shizuku / Shizuku / root | 三档能力提示需正确 |
| 显示器 | 1080p@60、1440p@60/120、4K@60 | 记录分辨率/刷新率 |
| 功能 | F1 全参数 / F2 单应用 / F3 焦点切换 | 每项单独一列结果 |

每个组合记录：**前置 / 操作步骤 / 期望 / 实际 / logcat 关键行 / 通过与否**。

### 7.4 系统层测试的特殊手段（本项目关键）

- **Shizuku 授权流**要单测难，改用**契约 + 真机冒烟**：`IUserService` binder 建连、`Job/YieldException` 恢复（Extend 的授权后恢复状态机）必须真机验证一次。
- **防砖回滚**：写脚本模拟"改分辨率→不确认→超时"循环 10 次，断言每次都回到原值。
- **热插拔/断连**：拔插 HDMI、拔插 USB 键鼠，断言 `DisplayMonitor`/`InputDeviceMonitor` 事件与 `restoreExternalInputToDefault()` 复位。
- **长稳**：F1 连接 ≥30 分钟，采样内存（`dumpsys meminfo`）无持续增长。
- **禁止**：用 mock 替身"证明"系统调用成功而无真机证据——见 §12.4。

---

## 8. Conventional Commits + 分支模型

### 8.1 提交格式

```
<type>(<scope>): <subject>

<body 可选：为什么这么改、影响范围>

<footer 可选：Refs #123 / BREAKING CHANGE: ...>
```

**type**：`feat | fix | docs | style | refactor | perf | test | build | ci | chore | revert`
**scope**（v1 三模块；Gradle 模块 `app | core | hidden-api-stub`，提交 scope 取**逻辑包名**，逻辑包边界见 TAD §3 与 ADR-0003）：`app | core-shizuku | core-display | core-input | core-overlay | core-model | core-data | hidden-api-stub | ci | docs`

**示例**：
```
feat(core-display): 新增 applyResolution 封装并抛出统一异常

将 Extend 的 ChangeResolution 包装为 DisplayController.suspend 接口，
平台异常映射为 DisplayConfigException，供 :app 的 feature/display 消费。
Refs #F1.2
```
```
fix(core-input): 断连时补调 restoreExternalInputToDefault

避免拔掉键鼠后指针停留在已失效 display 导致“指针消失”。
```

### 8.2 分支模型（trunk-based 轻量版）

- `main`：受保护，始终可构建、CI 绿。**禁止直推**。
- 功能分支：`feat/F1.2-resolution`、`fix/f3-pointer-lost`、`chore/ci-lint`；短生命周期（≤ 3 天，超则拆分）。
- 发布：`release/x.y`（CI 触发 `assembleRelease bundleRelease`，见 `.github/workflows/apk.yml` 的 `release/**`）+ 打 tag `vX.Y.Z`。
- 合入方式：Squash merge（保留单一可读提交）或 PR merge，禁止 force-push 到 `main`。

### 8.3 提交前检查（建议 pre-commit，可选）

- `spotlessApply`（格式化）
- `detekt`（静态检查，允许基线增量）
- 检查无 `local.properties` / `*.keystore` / `*.jks` 被暂存

---

## 9. 代码风格（Kotlin / Compose / Java 复用层）

### 9.1 基础

- Kotlin 官方风格：`gradle.properties` 已有 `kotlin.code.style=official`。
- **`.editorconfig`**（仓库根，新增）：
  ```ini
  root = true
  [*]
  charset = utf-8
  end_of_line = lf
  insert_final_newline = true
  indent_style = space
  indent_size = 4
  [*.{kt,kts}]
  max_line_length = 120
  [*.{java,xml}]
  indent_size = 4
  ```
- **Spotless + ktlint**（新增，多模块根 `build.gradle` 配置）：
  ```groovy
  // build.gradle（根）— 节选
  plugins {
      id 'com.diffplug.spotless' version '6.25.0' apply false
  }
  subprojects {
      apply plugin: 'com.diffplug.spotless'
      spotless {
          kotlin { target 'src/**/*.kt'; ktlint('1.3.1') }
          java   { target 'src/**/*.java'; googleJavaFormat() }
      }
  }
  ```
- **Detekt**（新增 `config/detekt/detekt.yml`，允许基线）：
  ```groovy
  // build.gradle（根）— 节选
  plugins { id 'io.gitlab.arturbosch.detekt' version '1.23.7' apply false }
  subprojects {
      apply plugin: 'io.gitlab.arturbosch.detekt'
      detekt { config.setFrom(files("$rootDir/config/detekt/detekt.yml")); buildUponDefaultConfig = true }
  }
  ```

### 9.2 命名与结构

- 包名（**已定**，ADR-0009）：`:app` = `dev.lumen.screen`；`:core` = `dev.lumen.core`。vendored 自 Extend 的 Java 代码迁移期可先保留原包跑通，**随后统一重命名到 `dev.lumen.*`**（重命名单独任务 + 证据）。
- Compose：`@Composable` 函数用 PascalCase 名词短语；**状态提升**到 ViewModel，`@Composable` 不持有业务状态；集合稳定 key。
- ViewModel：`StateFlow<UiState>` 单向数据流；一次性事件用 `Channel`/`SharedFlow`，禁止在 Composable 里直接调系统层。
- Java 复用层：**保持上游风格、最小改动**；如需改，加注释说明与上游 diff 意图，便于后续 merge。

### 9.3 明确禁止

- ❌ 通配符 import（`import xxx.*`）
- ❌ 无 issue/无任务卡编号的 `TODO` / `FIXME`
- ❌ `System.out.println`（用统一日志）
- ❌ 主线程阻塞（文件 IO / binder 调用 / `Thread.sleep`）
- ❌ 硬编码中文/英文界面字符串（进 `res/values/strings.xml` + `values-zh-rCN`）
- ❌ `GlobalScope`、未绑定生命周期的协程
- ❌ 把 `SecurityException`/`RemoteException` 裸抛到 UI

---

## 10. 任务拆分与验收标准（垂直切片）

### 10.1 垂直切片原则

一个任务 = **一条贯穿 UI → ViewModel → domain → data → 系统层的最小可验收路径**，而非"先写完所有 UI 再写所有逻辑"。

- 每个任务必须**可独立验收**（能给出真机可观测结果）。
- 横跨 = 拆分：如"F2 单应用投屏"拆为 `F2.1 启动到 display1`、`F2.2 主屏焦点独立`、`F2.3 移回主屏`、`F2.4 来源切换`。
- 依赖显式化：任务卡写 `依赖任务`；共享写作用域（write scope）不重叠，避免并发冲突（见 §12.1）。

### 10.2 任务卡与验收标准

- 模板见 §6.2；验收标准必须"可观测、可复现、可自动化优先"。
- 每个任务卡必须有**禁止触碰清单**与**可改范围**（用仓库相对路径）。

### 10.3 拆分粒度与并行

- 单个任务理想改动量：≤ 400 行 diff、≤ 1 个 feature 模块 + 必要 core 改动。
- 并行开发时，Lead 在 `docs/开发计划与任务拆分.md`（或 `docs/tasks/`）标注写作用域；重叠即需排序（用依赖）或拆分文件边界。

---

## 11. 给 AI Agent 的边界（红线）

> AGENTS.md 是简版摘要，本节是完整版，冲突时以本节为准。

### 11.1 允许改动范围

- 只改**任务卡 write scope 内**的文件。
- 跨模块改动必须先改任务卡并经 Lead 确认。
- 默认**不改**：`hidden-api-stub/**`、`*.aidl`、`LICENSE`、`.github/workflows/**`、`gradle/libs.versions.toml`（除非任务是"依赖升级"且经批准）。

### 11.2 禁止项（硬红线）

1. ❌ 修改 AIDL 事务号、删除/重排方法（见 §5.1）。
2. ❌ 未经证据核对修改 hidden-api-stub 桩。
3. ❌ 提交 `local.properties`、`*.keystore`、`*.jks`、任何密码/token。
4. ❌ 移除或改写 GPL-3.0 许可证头、上游版权声明。
5. ❌ 升级 AGP/Gradle/Kotlin/SDK 版本（除非专门任务 + ADR）。
6. ❌ 修改 CI 以绕过失败（如删测试、`continue-on-error`、关 lint 门禁）。
7. ❌ 伪造测试通过：mock 掉真实断言、删/跳过测试、把失败用例改期望值以迎合实现。
8. ❌ 声称"已真机验证"但无 logcat/截图证据。
9. ❌ 大范围无关重构夹带在功能 PR 内。
10. ❌ 在未读规格/契约的情况下凭臆想实现（见 §13 上下文工程）。

### 11.3 必须提供的可验证证据（每次交付）

- 构建：`./gradlew <module>:assembleDebug` 的**命令 + 末尾输出**。
- 测试：相关测试的**命令 + 通过/失败计数**；失败必须如实报告，不得隐瞒。
- 系统层改动：**真机 logcat 片段（含关键调用行与行号）或截图**。
- 变更：**PR diff 摘要 + 文件清单**，确认不越界。
- 若任何一项无法提供：**明确写"未验证 + 原因"**，不得以"应该没问题"替代。

### 11.4 确需外部/超范围时

- 不擅自扩大权限或修改环境；在交付说明里写清"受限项 + 建议由谁处理"。

---

## 12. 评审门禁（PR 检查清单）

### 12.1 通用门禁（每条都必须勾）

```markdown
## PR 门禁
- [ ] 关联任务卡（docs/开发计划与任务拆分.md 的 T-xxx / Fxx）与 PRD/TAD 章节
- [ ] 仅改 write scope 内文件；无关改动已移出
- [ ] `./gradlew <module>:assembleDebug` 通过（附输出）
- [ ] `./gradlew testDebugUnitTest`（相关模块）通过（附输出）
- [ ] `spotlessCheck` + `detekt` 无新增告警
- [ ] 提交信息符合 Conventional Commits，scope 为模块名
- [ ] 无密钥/local.properties/keystore 进入提交
- [ ] GPL-3.0 头完整；新增文件带头
- [ ] 文档同步：行为变更已更新规格/ADR 或注明无需
```

### 12.2 系统层 / AIDL 加严门禁

```markdown
- [ ] AIDL 事务号未改动（§5.1）
- [ ] hidden 桩变更附证据（dumpsys/javap/logcat/AOSP 链接）
- [ ] 真机验证：logcat 片段或截图已附
- [ ] 安全网：断连/异常路径有 restore 调用
- [ ] 防砖：回滚路径有测试或真机记录
```

### 12.3 UI/Compose 门禁

```markdown
- [ ] 状态提升到 ViewModel，@Composable 无业务状态
- [ ] 字符串进 strings.xml（含 values-zh-rCN）
- [ ] 深色模式/横竖屏不崩
- [ ] 关键交互有 Compose UI 测试或手测记录
```

### 12.4 评审者职责

- **不能只看 diff 通过**：必须抽验一条证据（如把命令重跑一次，或核对 logcat 行号真实存在）。
- 发现"伪造测试通过"→ 直接打回，记入 `docs/review/`，并在团队内通报。

---

## 13. 上下文工程（Context Engineering）

### 13.1 用 docs 作单一事实源

- Agent 每次开工**先读**：仓库根 `AGENTS.md` → 任务卡（`docs/开发计划与任务拆分.md` 的 T-xxx / Fxx）→ 任务卡引用的 PRD/TAD 章节 → 相关 `docs/research/*` 证据。
- 任务卡里写明"**必须读的文件与顺序**"，形成**上下文包**（附录 G）。

### 13.2 避免幻觉的硬手段

1. **要求引用文件行号**：Agent 说"某 API 存在/某行为如此"，必须给 `路径:行号`；无行号视为未验证。
2. **先读后改**：编辑任何文件前必须先读当前内容（文件观察策略要求），禁止凭记忆改。
3. **最小 diff**：只改必要行；大重构单独立任务。
4. **禁止臆造 API**：hidden-API/系统调用必须对照 `hidden-api-stub/` 或 `docs/research/*` 的证据；无证据先查证，不写"可能/大概"。
5. **不确定即停手**：规格缺失、契约冲突、需越权时，写清"卡点 + 选项 + 建议"，交 Lead 裁决，不猜。

### 13.3 上下文预算

- 长会话及时压缩已消费的工具输出（日志、diff、检索结果），保留结论与证据行号。
- 上下文包控制在"够用即止"：只给本任务相关的 PRD 章节/TAD 小节，不给整本。

---

## 附录 A · ADR 模板（复制为 `docs/adr/ADR-000N-<slug>.md`）

```markdown
# ADR-0001 · 主链路选用真实外接屏（displayId=1）而非虚拟屏

- 状态: accepted
- 日期: 2026-11-06
- 决策者: Lead
- 关联: PRD §4 P1 / TAD §1

## 背景
HyperOS 4+ 对第三方创建的虚拟屏（displayId≥2）有硬限制：`Activity launch is not allowed on a display id=2 that cannot host tasks`（Extend.log:177/6657），导致 F2 单应用投屏在虚拟屏上不可行。

## 选项
1. 虚拟屏承载 task（需 root + LSPosed hook DisplayManagerService）
2. 真实外接屏 displayId=1（DP Alt Mode）
3. PC 接收端 + 编码串流

## 决策
选 2：主链路走真实外接屏，虚拟屏仅作无 DP 机型降级。

## 后果
- 正：F1/F2/F3 在 Shizuku 下即可实现；无需 PC 端；稳定性高。
- 负：依赖设备支持 DP Alt Mode（小米平板 6 系列已确认）；无 DP 机型需降级分支。
- 需跟进：真机验证 HyperOS 对真实屏"扩展/单应用"的默认行为（TAD §9）。
```

## 附录 B · 任务卡模板

见 §6.2（完整可复制）。

## 附录 C · PR 模板（`.github/pull_request_template.md`）

```markdown
## 变更概述
<!-- 一句话说明改了什么、为什么 -->

## 关联
- 任务卡: docs/开发计划与任务拆分.md#T-xxx（或 docs/tasks/Fxx-*.md）
- PRD/TAD: §
- ADR: ADR-000N（如涉及取舍）

## 证据
- 构建命令与输出:
- 测试命令与通过情况:
- 真机 logcat/截图（系统层改动必填）:

## 自查
- [ ] 仅改 write scope 内文件
- [ ] 无明显无关重构
- [ ] 文档已同步（或注明无需）
```

## 附录 D · Definition of Done 速查

见 §6.1（三层 DoD）。

## 附录 E · Commit 规范速查

```
feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert (<scope>): <subject>
scope: app core-shizuku core-display core-input core-overlay core-model core-data hidden-api-stub ci docs
```

## 附录 F · 模块级 AGENTS.md 模板（仅在需要时创建）

```markdown
# AGENTS.md · core-shizuku（`:core` 内逻辑包）

本模块承载 Shizuku/hidden-API/AIDL 契约，改动风险最高。

## 额外红线
- IUserService.aidl 事务号冻结，只末尾追加。
- 改 hidden 桩必须附证据（dumpsys/javap/logcat）。
- 任何 public 方法签名变更需 ADR。

## 验证
./gradlew :core:compileDebugJavaWithJavac
真机冒烟：绑定 IUserService 并调用 setScreenPower。
```

## 附录 G · 上下文包模板（任务开工前由 Lead 生成）

```markdown
# 上下文包 · F1.2 分辨率调整与防砖回滚
请按顺序阅读：
1. AGENTS.md（仓库根）
2. 任务卡 F1.2（docs/开发计划与任务拆分.md#T-022，或 docs/tasks/F1.2-resolution.md）
3. docs/PRD.md §5 F1.2
4. docs/技术架构设计.md §5.2
5. docs/research/codebase-reuse.md（ChangeResolution 复用位置）
约束：只改 app/.../feature/display/** 与 core/.../display/** 的 applyResolution 封装；
不得改 ChangeResolution.java 内部事务逻辑与任何 AIDL。
交付：构建+单测命令输出、真机 logcat 片段、PR diff。
```

---

## 附录 H · 落地清单（接入现有文档）

| # | 动作 | 产出 | 状态建议 |
|---|---|---|---|
| 1 | 仓库根放 `AGENTS.md`（简版） | `AGENTS.md` | 立即 |
| 2 | 建 `docs/adr/`，把"真实屏 vs 虚拟屏""Shizuku vs root""GPL-3.0 选型"写成 ADR-0001~0003 | ADR 文件 | M1 前 |
| 3 | 每个 F 编号拆成任务卡（登记到 `docs/开发计划与任务拆分.md`，明细按需放 `docs/tasks/`） | 任务卡 | 逐迭代 |
| 4 | 根 `build.gradle` 接入 spotless + detekt，加 `.editorconfig` | 构建配置 | M1 |
| 5 | 加 `.github/pull_request_template.md`、`.github/ISSUE_TEMPLATE/{bug_report,feature_request}.md`（已完成） | 模板 | 已完成 |
| 6 | CI 增加 `./gradlew spotlessCheck detekt testDebugUnitTest lint`（在现有 apk.yml 或新 lint.yml） | CI | M1 |
| 7 | ~~把 PRD/TAD "待定/建议"项落成 ADR~~（已完成：项目名/包名/minSdk/接线方式见 ADR-0001/0008/0009 与 PRD §13） | 决策留痕 | 已完成 |
