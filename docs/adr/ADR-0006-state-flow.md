# ADR-0006 · 状态：MVVM+StateFlow，弃静态单例

- **状态**：Accepted（2026-11-06）
- **背景**：Extend 的 `State.java` 是全静态单例，是全局可变状态耦合源；本应用状态空间小，完整 MVI 样板成本 > 收益。
- **决策**：**MVVM + Repository + StateFlow + Coroutines**；每 feature 一个 `UiState`（单状态）+ 一次性 `Event`（`SharedFlow`）；全局单例改由 `AppContainer` 提供 + 构造注入；Extend 的 `Job/YieldException` 状态机保留在 Java 层，用 `suspendCancellableCoroutine` 桥接。不引入完整 MVI 框架。
- **后果**：天然单向数据流、可测试；禁止新增 `global static` 可变态。
