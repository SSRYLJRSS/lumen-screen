# ADR-0008 · minSdk 29

- **状态**：Accepted（2026-11-06）
- **背景**：目标设备均 HyperOS 4+（Android 14/15 底座）。原 `minSdk 26` 引入大量 `<33/<34` 死分支（`createVirtualDisplay` 10 参/4 参、`isExternal` Q 分支），维护面大。
- **决策**：`minSdk 29`（Android 10），`compileSdk 37` / `targetSdk 37`。若未来需向下兼容再评估；若需极简可进一步到 31（走新 ADR）。
- **后果**：减少死分支；`AGENTS.md` §3 已从 26 更新为 29。
