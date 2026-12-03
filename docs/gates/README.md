# 闸门证据目录（docs/gates）

> 每个前置闸门的**真机证据**（命令原文 + 输出 + 判读）存档于此。M0 由任务 **T‑001** 建立本目录。
> 三闸门定义见 [`../adr/ADR-0010-gates.md`](../adr/ADR-0010-gates.md) 与 [`../PRD.md`](../PRD.md) §14。

| 闸门 | 阶段 | 目标 | 证据文件 | 状态 |
|---|---|---|---|---|
| **G1 硬件真相** | M0 | 扩展坞为 DP Alt Mode，`dumpsys display` 见 external / HDMI 外接屏 | [`G1-hardware.md`](G1-hardware.md) · [实测结果](G1-result-2026-11-06.md) | ✅ **完整 PASS**（小米平板6 Pro 23046RP50C/liuqin，Android 17 SDK37，root 可用；外接屏 Mi Monitor 2560×1440@60 **displayId=2**、**canHostTasks=true**；已实测成功把 Activity 启动到外接屏且平板主屏独立 → 扩展/F2 可行） |
| **G2 构建骨架** | M0 | 最小三模块骨架 `assembleDebug` 通过 | `G2-build.md`（待建） | ⏳ 未开始 |
| **G3 真机行为** | M1 | `setLaunchDisplayId(1)` 起第三方 App + 主屏独立；输入绑定→复位无指针丢失 | `G3-runtime.md`（待建） | ⏳ 未开始 |

## 规则
- 证据须为**命令原文 + 完整输出片段**（含关键行）或**截图**；禁止只写结论。
- G1 若 FAIL（非 DP Alt Mode）：v1 方案不成立，按评审 §5 回退（降为调研 / 收窄范围 / P2 再议）。
- 任一闸门未过，**不得进入 M2+ 功能开发**。
