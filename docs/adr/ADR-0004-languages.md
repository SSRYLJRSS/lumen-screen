# ADR-0004 · 语言：Kotlin+Compose UI / 纯 Java 平台层

- **状态**：Accepted（2026-11-06）
- **背景**：UI 目标是"克制极简（类 Apple）"，Compose 的 `MaterialTheme` token 化、200ms 过渡、SegmentedPill 成本远低于 XML；平台层含脆弱 hidden-API/refine 代码，重写风险大。
- **决策**：UI/ViewModel/Repository 用 **Kotlin 2.1.x + Compose(Material3)**；平台层（`shizuku/display/input/overlay`）**强制纯 Java、不引入 Kotlin/Compose 插件**（防 `dev.rikka.tools.refine` 注解处理与 AGP9 内建 Kotlin 的字节码 transform 冲突）；跨语言只走 `interface + DTO` / AIDL；系统窗口（悬浮球/黑屏页/Presentation/触控板）用传统 View。
- **后果**：需守住"平台模块纯 Java"纪律；Kotlin 侧禁止直接引用 `State` 静态单例。
