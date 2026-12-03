# ADR-0011 · 显示源与投屏架构重选（物理 extend vs 自建虚拟屏）

- 状态：Proposed（Supersedes ADR-0001 的『显示源』部分与 TAD D1 / §11 的 v1 限定）
- 日期：2026-12-03
- 决策者：Lead（用户）+ 编码 Agent

## 背景
ADR-0001 曾定 v1 唯一主路径 = 物理外接屏 displayId=1（虚拟屏移出 v1）。用户 2026-12-03 提出新目标：自建虚拟屏、分辨率/刷新/DPI 自由、支持无线、单应用独立。且本机实测出现矛盾：11-06 canHostTasks=true / am start --display 2 成功；12-03 镜像模式 canHostTasks=false + SecurityException。

## 证据
- gates/G1-result-2026-11-06：canHostTasks=true、am start --display 2 成功（E1）。
- 2026-12-03 真机：displayId=2、mirror、canHostTasks=false、SecurityException、DisplayModeDirector 只认 0/1（E1）。
- hyperos-features §3.2/§5：投影虚拟屏承载 Activity 被拒（uid=0 亦拒，E2）；Shizuku 无 root 改不了 flags（E3）。
- review/00 §1.2：trusted(projection=null) 虚屏是否被拦未验证（E4）。
- 设备具备 root（Magisk/Thanox，ADB shell su 被拒但 Shizuku server 为 root）。
- 2026-12-03 只读实测：外接屏 displayId=2、canHostTasks=false、FLAG_PRESENTATION+FLAG_TRUSTED；内屏 id0 canHostTasks=true；无 LSPosed/Zygisk 模块框架，仅 Magisk+Shizuku；`cmd display set-user-preferred-display-mode 1920 1080 120 2 false` 无法改变外接屏 active（仍 2560×1440@60）→ 物理 id2 刷新/分辨率不可调。

## 待决（Phase 0 决定）
E0 状态考古 / E1 扩展模式可达性 / E2 trusted 虚屏承载 / E3 Presentation / E4 旧版对照 / E5 root hook / E6 单应用捕获 / E-refresh 档位。

## 暂定决策（Proposed）
1. 显示源不再硬编码 displayId；外接屏动态枚举，canHostTasks 取决于镜像/扩展模式。
2. 路线优先级：E5(root增强) > E1(物理 extend=A) > E3(虚拟屏镜像=C) > D(纯镜像)；路线 B(虚拟屏承载独立App) 仅 E2 通过且优于 A 时选。
3. 分辨率/刷新自由仅靠自建虚拟画布可实现；无 root 时物理输出 ≤ 显示器原生，不承诺物理模式改变。
4. 无线投屏作为新范围，需 Lead 确认后单列 ADR-0012。

## 后果
- TAD D1 / §11『不移植虚拟屏类、删除虚拟屏专有类』被修订。
- PRD『v1 非目标含无线』『T2 虚拟屏备用』需重评。
- 旧『虚拟屏移出 v1』作废；须 Lead 书面确认范围。

## 替代方案
见计划 §3/§4 与 docs/research/hyperos-features.md、docs/review/00。