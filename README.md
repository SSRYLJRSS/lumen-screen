# Lumen（流明）

> 面向澎湃 HyperOS / Android 的手机与平板（USB-C DP Alt Mode）的开源**有线投屏**应用：
> **USB‑C DP Alt Mode → 扩展坞 → HDMI 显示器**。
> 许可 **GPL‑3.0** · 包名 `dev.lumen.screen` · 当前版本 **v0.22.0**（构建产物不入库，见 Releases / 本地构建）。

## 现在是什么状态

- 构建产物（APK）不入库；Debug APK 请在本地 `cd lumen && ./gradlew.bat :app:assembleDebug` 生成，或见 GitHub Releases。
- 依据 `lumen-research-20261123` 调查报告（手机/平板环境实测）修复了 P0/P1 缺陷，并按「克制极简 · 类 Apple」重做了整体 UI（见下「本轮更新」）。
- 源码工程在 [`lumen/`](lumen/)（三模块 Gradle：:app / :core / :hidden-api-stub，自带 gradlew）。

## 目录结构

| 路径 | 用途 |
|---|---|
| [`lumen/`](lumen/) | **主应用源码**（唯一活动工程，Kotlin + Compose + 纯 Java 平台层） |
| [`docs/`](docs/) | 项目文档：PRD / 技术架构 / ADR / UI 规范 / 计划 / 评审 |
| [`lumen-research-20261123/`](lumen-research-20261123/) | 调查报告资料包（本机实测 + 源码审计 + 修复建议 + 参考源码） |
| [`reference/`](reference/) | 上游参考实现（只读）：`android-display-extend`、`android-display-mirror`、`lumen-demo` |
| [`builds/`](builds/) | 构建产物（最新 APK） |
| [`_archive/`](_archive/) | 归档：旧 APK / 日志 / 压缩包 / 历史脚本（见 [`_archive/README.md`](_archive/README.md)） |
| `.keystore/` | 发布签名密钥（不纳入版本管理） |
| `.github/` | Issue / PR 模板 |

## 构建

```bash
cd lumen
./gradlew.bat :app:assembleDebug        # 编译 debug APK（Windows）
# ./gradlew :app:assembleDebug          # Linux/macOS
./gradlew.bat :core:testDebugUnitTest   # 单元测试
```
产物：`lumen/app/build/outputs/apk/debug/app-debug.apk`。工具链：JDK 21 / Gradle 9.8.1 / AGP 9.4.1 / compileSdk 37 / minSdk 29。

## 功能（v1）

| 功能 | 说明 |
|---|---|
| **显示参数** | 分辨率 / 刷新率 / DPI / 旋转 / 音频；改分辨率/DPI 走 **8 秒确认 + 超时自动回滚**，防黑屏 |
| **应用投屏** | 把单个 App 投到外接屏，平板主屏保持独立可用 |
| **悬浮球切键鼠** | 一键把键鼠焦点在平板 / 外接屏间切换（蓝牙/有线鼠标均可），长按收回平板 |
| **镜像同屏** | MediaProjection 采集平板画面镜像到外接屏 |

## 本轮更新（v0.20.0）

**修复（依据调查报告）**

- **P0-1** Manifest 增加 `WRITE_SECURE_SETTINGS`，并用 `checkSelfPermission` 真校验授权（不再被 `pm grant` 的假成功蒙混）。
- **P0-2/3** 模式切换改 `storeMode=true` 并用 `getSupportedModes()` 的精确宽高/刷新率；UI 明确区分「逻辑分辨率（缩放）」与「物理输出模式」，不再谎报。
- **P0-4** `MirrorService` 在 `createVirtualDisplay` 前注册 `MediaProjection.Callback`；尺寸取自外接屏真实 metrics；同一 token 只创建一次、后续仅 resize/setSurface。
- **P1** UI 读取真实 active mode（`cmd display get-active-mode`，非 `Display.getMode()`）；8 秒回滚仅在真正成功时启动并显示倒计时；悬浮球过滤虚拟屏、长按不再误触发点击。

**UI 重做**

- 深/浅双主题 + 单一强调色（#6C8CFF），大标题、留白、圆角卡片、自绘矢量图标（无第三方图标依赖）。
- 底部四页签 **首页 / 显示 / 应用 / 设置**，常用操作集中在首页（状态卡 + 镜像/扩展分段 + 主按钮 + 键鼠一键切换 + 悬浮球开关），不再散落在层层目录。
- 用「分辨率 / DPI / 旋转」等大众词汇替代内部 F1/F2/F3 术语。

## 文档导航

| 文档 | 内容 |
|---|---|
| [`docs/PRD.md`](docs/PRD.md) | 产品需求 |
| [`docs/技术架构设计.md`](docs/技术架构设计.md) | 技术架构 |
| [`docs/设计规范-UI.md`](docs/设计规范-UI.md) | UI 设计系统（克制极简） |
| [`docs/adr/`](docs/adr/) | 架构决策记录 |
| [`lumen-research-20261123/README.md`](lumen-research-20261123/README.md) | 本轮修复依据的调查报告 |
| [`AGENTS.md`](AGENTS.md) | 编码 Agent 常驻约束（必读） |

## 许可

GPL‑3.0，见 [`LICENSE`](LICENSE)。参考实现 `android-display-extend` / `android-display-mirror` 同为 GPL-3.0，仅作参考、保留其版权声明。
