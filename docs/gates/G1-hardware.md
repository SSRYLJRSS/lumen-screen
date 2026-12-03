# G1 · 硬件真相自检（DP Alt Mode / displayId=1）

> 目的：**在写任何功能代码前**，先用真机确认「平板 → USB‑C 扩展坞 → HDMI 显示器」这条路能作为**真实外接屏 `displayId=1`** 出现（而非 DisplayLink 软屏、或根本没通视频）。这是 v1 方案的**总前提**。
> 关联：[`../adr/ADR-0001-display-source.md`](../adr/ADR-0001-display-source.md)、[`../adr/ADR-0010-gates.md`](../adr/ADR-0010-gates.md)。

## 一、准备
1. 平板 → **USB‑C 扩展坞**（须支持 **DP Alt Mode**，常见带 HDMI 口且标注 4K/DP）→ **HDMI 显示器**。
2. 平板开发者选项 → 打开 **USB 调试**；用数据线把平板连到电脑，`adb devices` 能列出设备。
3. 显示器点亮、平板上能看到「有线投屏 / 扩展显示」的系统提示（若能）。

## 二、采集命令（复制即用）

```bash
# 0) 设备在线
adb devices

# 1) 所有显示设备（关键）
adb shell dumpsys display | grep -iE "DisplayDeviceInfo|mDisplayId|uniqueId|type=|HDMI|external|FLAG_TRUSTED|real "

# 2) 简洁版（只看每块屏摘要）
adb shell dumpsys display | grep -i "DisplayDeviceInfo"

# 3) 逻辑分辨率 / 密度
adb shell wm size
adb shell wm density

# 4) 若怀疑是 DisplayLink（软屏）：看 vendor/名字里是否含 DisplayLink
adb shell dumpsys display | grep -iE "displaylink|vendor"
```

> 建议把 `dumpsys display` 完整输出存一份：`adb shell dumpsys display > g1-dumpsys.txt`，作为证据附件。

## 三、判读表

| 观察到 | 判定 | 说明 |
|---|---|---|
| 出现 `mDisplayId=1` 且 `type=HDMI`（或 `type=external`）、`FLAG_TRUSTED` | ✅ **G1 PASS（DP Alt Mode）** | v1 方案成立，可开工 M0 |
| 只有 `mDisplayId=0`（内置屏），无任何 external/HDMI | ❌ **G1 FAIL** | 视频没通：检查扩展坞是否 DP Alt Mode、线材、平板型号是否支持 DP |
| 出现 `displaylink` / `vendor=DisplayLink` | ❌ **G1 FAIL（DisplayLink）** | 软屏，不可承载 Activity，v1 不支持 |
| 出现 displayId 0 和 1，但显示器画面与平板**完全相同** | ✅ PASS（默认镜像） | 正常；扩展用 `setLaunchDisplayId(1)` 启动即可，不改 G1 结论 |
| 出现 displayId≥2 的新屏 | ⚠️ 慎用 | 可能是虚拟屏（HyperOS 有 `cannot host tasks` 限制），不作为 v1 主路径 |

**G1 通过的最低标准**：存在一块 `mDisplayId=1`、可承载任务的**真实**外接屏。

## 四、结果记录（请填写，存为 `docs/gates/G1-hardware.md` 的一部分）

| 项 | 值 |
|---|---|
| 平板型号 / HyperOS 版本 | |
| 扩展坞型号（是否标注 DP Alt Mode） | |
| 显示器型号 / 分辨率 / 刷新率 | |
| `adb devices` 是否在线 | |
| 外接屏 `displayId` | |
| 外接屏 `type`（HDMI/external/…） | |
| 是否 `FLAG_TRUSTED` | |
| 是否出现 DisplayLink | |
| **G1 结论（PASS/FAIL）** | |
| 证据附件（dumpsys 文件/截图路径） | |

## 六、本机实测结果（2026-11-06，已填）
- 外接屏：**Mi Monitor**，2560×1440@60，`type=EXTERNAL`、`FLAG_TRUSTED`、`StablePhysicalDisplayId=4639175559211316228`、port=4；`mExternalDisplayConnected=true`。
- 内置屏：1800×2880，displayId=0。
- **外接屏 displayId = 2**（非 1）；**canHostTasks = true**（探针 Demo 真机确认，并已实测成功在外接屏启动 Activity）。
- 设备 **有 root**（`su` 可执行 dumpsys）。
- 详见 [`G1-result-2026-11-06.md`](G1-result-2026-11-06.md)。结论：**完整 PASS；扩展/F2 实测可行**。

## 五、常见问题
- **扩展坞只有 USB 口没 HDMI / 便宜扩展坞**：多半**不支持 DP Alt Mode**，视频不通 → G1 FAIL。
- **平板是「小米平板 6 基础款」**：其 DP Alt Mode 支持存在争议（6 Pro / 6S Pro 明确支持）；以本自检结果为准。
- **能投但只是「镜像」**：不影响 G1；镜像本就是 F1 的一个模式。
- **接上后平板发热/黑屏**：先断开重连，确认 8 秒回滚机制（M1 才实现）。
