# ADR-0005 · DI：手写 AppContainer 起步（Hilt 门槛启用）

- **状态**：Accepted（2026-11-06）
- **背景**：DI 图小（6–8 个系统适配器 + 少量 Repository）；Hilt 引入 KSP + Gradle 插件 + AGP9 兼容变量，与 refine/AIDL 正交，抬高 R7 构建失败概率，ROI 低。
- **决策**：v1 用 **手写 `AppContainer`（ServiceLocator + 构造注入）**，零代码生成。**Hilt 门槛（G2）**：若 M0 spike 能在 30 分钟内跑通 `@HiltViewModel` 注入 + `assembleDebug`，则升级启用 Hilt（本 ADR 标 Superseded）；否则保持手写。
- **后果**：无构建风险；feature 增多/需统一作用域与测试替身时再评估 Hilt。
