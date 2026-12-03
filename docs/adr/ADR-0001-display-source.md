# ADR-0001 · 显示源：真实外接屏 displayId=1 为主，虚拟屏移出 v1

- **状态**：Superseded（显示源部分，2026-12-03 由 ADR-0011 取代；原 Accepted 2026-11-06）
- **背景**：HyperOS 4+ 对虚拟屏 `displayId≥2` 有 `cannot host tasks` 硬限制（E2：`Extend.log:177` 117 次）；`projection-backed displays are mirror-only on android 17`（源码自注）。目标平板均支持 DP Alt Mode → 真实外接屏 `displayId=1`（`FLAG_TRUSTED`）可承载 Activity。
- **决策**：v1 唯一主路径 = USB-C DP Alt Mode 真实外接屏 `displayId=1`；镜像用系统默认，扩展用 `setLaunchDisplayId(1)` 单应用/全屏 + 主屏独立。虚拟屏 / MediaProjection 兜底移出 v1，列 P2 实验。
- **后果**：无需 root（Shizuku 足够）；实现走 Extend 已跑通的真实屏 API；无 DP 机型不覆盖（P2 再议）。前提：扩展坞必须 DP Alt Mode（非 DisplayLink）——见 ADR-0010 / R1。

## 附录 A · 实测修正（2026-11-06）
- 本机（Xiaomi 平板 + 扩展坞 + HDMI）实测：外接屏 `Mi Monitor` 2560×1440@60，`type=EXTERNAL`、`FLAG_TRUSTED`，但 **displayId=2（非 1）**，且当前 **`canHostTasks=false`**。设备有 root。
- 因此：**实现必须动态枚举外接屏**（按 `type=EXTERNAL`/`uniqueId`），**禁止硬编码 displayId=1**（原决策中的"1"仅为示例）。
- **`canHostTasks=false` 是 F1 扩展 / F2 的前置硬指标**：需在系统切「扩展/电脑模式」后复核是否变 `true`；若始终 false，则 v1 仅能镜像，扩展/F2 需降级或走 root/LSPosed（P2）。详见 [`../gates/G1-result-2026-11-06.md`](../gates/G1-result-2026-11-06.md)。

## 附录 B · 实测结论更新（2026-11-06，探针 Demo 真机）
- 设备：小米平板 6 Pro `23046RP50C`（codename liuqin），Android 17（SDK 37），**root 可用**。
- 外接屏 `Mi Monitor` 2560×1440@60，**displayId=2**、`type=EXTERNAL`、**`canHostTasks=true`**。
- 用 `am start --display 2` **成功**把测试 Activity 启动到外接显示器，且**平板主屏独立**显示另一页 → **扩展 / F2 确认可行**。
- 前一版附录A 的 `canHostTasks=false` 与本次（2026-12-03）实测 `false` 一致，说明 **`canHostTasks` 随『镜像/扩展(桌面)模式』变化**（并非误读）：附录A 的 false 对应镜像模式，本条 true 对应扩展模式。displayId 仍须**动态枚举**（本机=2）。详见 ADR-0011。
