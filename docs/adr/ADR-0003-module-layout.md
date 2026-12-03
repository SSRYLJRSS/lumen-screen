# ADR-0003 · 工程形态：v1 三模块

- **状态**：Accepted（2026-11-06）
- **背景**：13 模块（`:core:{common,model,shizuku,display,input,overlay}` + `feature:*`）配置成本高，且 `ServiceUtils` 被 display/input/overlay 全部调用，拆细只带来循环依赖风险、无隔离收益；Hilt/refine 构建坑翻倍。
- **决策**：v1 用 **三模块** `:app` / `:core` / `:hidden-api-stub`；逻辑包边界（`core.display` 等）以目录形式保留；规模上来再拆 13 模块（零迁移成本）。
- **后果**：构建快、重构自由；后期需拆模块。`AGENTS.md` §2 已同步为三模块口径。
