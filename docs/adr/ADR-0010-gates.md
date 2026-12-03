# ADR-0010 · 三道前置闸门

- **状态**：Accepted（2026-11-06）
- **背景**：评审发现三个"阻断级"前提未被证据证实，若不先验证，整套方案可能建立在沙地上。
- **决策**：进入 feature 开发前必须全绿：
  - **G1 硬件真相（M0）**：`dumpsys display` 确认 external、`type=HDMI`、`displayId=1`，且非 DisplayLink。
  - **G2 构建骨架（M0）**：最小骨架 `assembleDebug` 通过（+ Hilt 门槛若启用）。
  - **G3 真机行为（M1）**：`setLaunchDisplayId(1)` 起第三方 App 且主屏独立；输入绑定→复位无指针丢失；附 `dumpsys`/logcat。
  任一失败按评审 §5 回退（降级为调研 / 降 Hilt / 降 AGP / 收窄范围）。
- **后果**：M0/M1 各含 gate，未过不得进入 M2+。
