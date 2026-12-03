# 架构决策记录（ADR）索引 · Lumen

> 每条 ADR 记录一个**已定**的架构决策及其理由。变更决策须新增 ADR 并在旧 ADR 标 `Superseded by`。
> 关联：[`../技术架构设计.md`](../技术架构设计.md) · [`../review/00-架构复盘与评审.md`](../review/00-架构复盘与评审.md)

| ADR | 决策 | 状态 |
|---|---|---|
| [0001](ADR-0001-display-source.md) | 显示源：真实外接屏 displayId=1 为主，虚拟屏移出 v1 | Accepted |
| [0002](ADR-0002-code-source-vendored.md) | 代码来源：vendored core，非 in-place fork | Accepted |
| [0003](ADR-0003-module-layout.md) | 工程形态：v1 三模块 | Accepted |
| [0004](ADR-0004-languages.md) | 语言：Kotlin+Compose UI / 纯 Java 平台层 | Accepted |
| [0005](ADR-0005-di.md) | DI：手写 AppContainer 起步（Hilt 门槛启用） | Accepted |
| [0006](ADR-0006-state-flow.md) | 状态：MVVM+StateFlow，弃静态单例 | Accepted |
| [0007](ADR-0007-capability-honesty.md) | 能力承诺坦诚降级（音频/F3/扩展桌面） | Accepted |
| [0008](ADR-0008-minsdk.md) | minSdk 29 | Accepted |
| [0009](ADR-0009-naming-license.md) | 命名/许可：Lumen / dev.lumen.screen / GPL-3.0 / 无 PC | Accepted |
| [0010](ADR-0010-gates.md) | 三道前置闸门（M0 硬件/M0 构建/M1 真机） | Accepted |
