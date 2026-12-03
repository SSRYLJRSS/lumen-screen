# Lumen 投屏/虚拟屏研究资料包

> 版本：2026-11-23
> 适用：Lumen 后续 PC 端开发、HyperOS 4（Android 17 / SDK 37）手机/平板、Shizuku 或 root 环境
> 说明：本包是调研资料 + 修复建议 + 参考源码摘录，不包含 Lumen 源码修改；Lumen 源码仍在 `/root/workspace/lumen-project` 或你的 PC `F:\vibecode\touping\lumen`。

## 快速结论

1. **2K 平板在 SurfaceFlinger/GPU 允许时可以创建 4K 虚拟屏，但“4K 虚拟屏 / 4K 输出 / 4K 编码”是三层**：本机 `MAX_VIRT_DISPLAY_DIM=4096`，3840×2160 在允许范围（需真机 smoke test）；外接 Mi Monitor 4K 只有 30Hz，本机硬件编码器 4K 实测仅 17–38fps，所以本机现实档是 **4K30**，不是 4K60/144。
2. **通用软件不能硬编码本机**：运行时探测 `ro.surface_flinger.max_virtual_display_dimension`、`Display.getSupportedModes()`、`MediaCodecInfo.VideoCapabilities`/`PerformancePoint`，按设备生成 4K30/2K60/1080p120 档位；4K 创建失败自动回退 2K。
3. **现有 Lumen 的 4 个 P0**：Manifest 缺 `WRITE_SECURE_SETTINGS` 且 `pm grant` 假成功；模式切换只写 user preference；`setForcedDisplaySize` 只改逻辑尺寸；`MirrorService` 未注册 `MediaProjection.Callback`。先修这 4 个，再谈 4K/无线。
4. **虚拟屏实现**：Shizuku shell uid 2000 + `IDisplayManager.createVirtualDisplay(config, callback, projection=null, "com.android.shell")`；`projection=null` 才能 `canHostTasks=true` 承载 App；绑定 MediaProjection 的虚拟屏在 Android 17 只能 mirror。
5. **无线**：短期集成 `android-display-mirror`（AirPlay 2/1、Moonlight/Sunshine、DisplayLink）；中期自研 scrcpy 兼容协议（4K30/2K60/1080p120，按编码器实测）；不建议先自研 Miracast。

## 目录

| 路径 | 内容 |
|---|---|
| `REPORT.md` | 总报告：症状→根因、本机基线、P0/P1/P2、HyperOS 4 适配、虚拟屏/无线方案、验收顺序 |
| `lumen-audit.md` | 完整源码审计 37 条（P0×4/P1×17/P2×16），文件:行号/证据/修复 |
| `android-platform.md` | Android 17 平台调研：setForcedDisplaySize、Display.Mode/setUserPreferredDisplayMode、MediaProjection、VirtualDisplayConfig、ACCESS_LOCAL_NETWORK、EDID |
| `wireless-casting.md` | 有线/无线投屏路线：MediaProjection+MediaCodec、scrcpy/WebRTC/Miracast、Mirror/Extend、M1–M4 |
| `4k-virtual-display.md` | 4K 虚拟屏/帧率/设备无关能力矩阵与 Capability Probe 设计 |
| `device-inventory.md` | 本机 Xiaomi Pad 6 Pro 系统/显示/编码/音频/WiFi 基线 |
| `runtime-evidence.md` | 本机实测证据（假授权、模式偏好、UI 错值、输入残留） |
| `lumen-fix-plan.md` | 按 P0/P1/M4/M5 的可执行修复清单与代码片段 |
| `device-matrix.csv` | 设备类别/Android 版本/4K 策略验收矩阵 |
| `capability-profile-xiaomi-pad6pro.json` | 本机 Capability Probe 样例（字段结构可复用；数值不是产品上限） |
| `capability-probe.sh` | PC `adb` 侧能力采集脚本 |
| `device/` | 原始 `getprop`/`dumpsys`/codec XML/display 快照 |
| `reference-code/` | Extend/Mirror 关键源码摘录（GPL-3.0，见其 README 与 LICENSE） |

## 使用建议（PC 端开发顺序）

1. 读 `REPORT.md` §0/§1/§4，再读 `lumen-fix-plan.md` §1：先修 4 个 P0。
2. 用 `capability-probe.sh` 在目标机采集，建立 `capabilities.json`；不要把本机 `SM8475`/`4096` 写死。
3. 按 `4k-virtual-display.md` §2/§3 实现 API 34+ `VirtualDisplayConfig` 与 API 33 legacy 分支；按 §4 做档位策略。
4. M4 虚拟屏参考 `reference-code/extend/CreateVirtualDisplay.java` 与 `ManagedVirtualDisplayActivity.java`；M5 无线参考 `wireless-casting.md` §5/§6 和 `reference-code/mirror/`。
5. 每次发布前跑 `4k-virtual-display.md` §6 的设备矩阵：至少 2K 平板、1080p 手机、4K 外接屏、Android 13/14/15/16/17、Shizuku/root 两种授权。

## 许可与安全

- 本包内 `reference-code/` 为 GPL-3.0 代码摘录，仅用于参考；正式集成需遵守 GPL-3.0（保留版权、提供源码、附 LICENSE）。
- 修改显示参数/输入路由有黑屏/键鼠丢失风险；产品必须保留自动回滚、输入恢复和失败回退。
- 不要在没有用户确认的情况下自动改系统设置；Shizuku/root 权限仅用于用户明确开启的功能。
