# ADR-0002 · 代码来源：vendored core，非 in-place fork

- **状态**：Accepted（2026-11-06）
- **背景**：`android-display-extend` 的 `State.java` 是全静态单例（`static Job currentJob`、`static MutableLiveData uiState`、`static IUserService userService` …），UI 与 `R/Pref/Fragment` 深度耦合。若在同一仓库留旧 UI 又加 Compose 新 UI，会产生双 UI/双 State/双 R 长期混乱、模块图脏、GPL 声明边界模糊。Extend 也非 library 形态（app 模块 + 资源 + Fragment），不能直接 `implementation(project())`。
- **决策**：新建 Lumen 工程；把 Extend 的 `shizuku/`（含 `IUserService.aidl`）、`display/`（去虚拟屏专有类）、`input/`、`overlay/` 及 `hidden-api-stub` **vendored 为 `:core` 纯 Java 平台模块**；状态出口用接口 + StateFlow 重写；保留 `upstream` remote 只读；`android-display-extend/` 目录只读（构建基线 + 参考）。
- **后果**：工程卫生好、GPL 溯源清晰；需一次性搬移 + 改包名 `dev.lumen.*`；Apache-2.0 片段（如 scrcpy）可共存。
