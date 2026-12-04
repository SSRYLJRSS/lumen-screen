# Lumen（流明）

> 开源、免费的 Android（HyperOS）**USB-C 有线投屏 / 扩展显示** App —— 经 DP Alt Mode → 扩展坞 → HDMI 显示器，把平板投到真实显示器，支持显示参数调节、单应用投屏、悬浮球一键切换键鼠焦点。

**许可证：GPL-3.0-or-later** · 无 Windows/PC 端组件 · 需要 Shizuku（键鼠切换）与 root（显示参数/启动应用）

---

## 功能

| 编号 | 功能 | 说明 |
|---|---|---|
| **F1** | 有线投屏 + 显示参数 | 镜像（整屏复制）与扩展（独立桌面）两种模式；分辨率 / DPI / 刷新率 / 方向可调（8 秒自动回滚防砖）；音频输出设备可见与切换（能力坦诚：可靠档=跟随系统） |
| **F2** | 单应用投屏 | 把指定 App 单独投到外接屏，平板主屏仍可独立操作；记住上次投的应用，一键重开 |
| **F3** | 悬浮球切键鼠焦点 | 悬浮球点击 = 键鼠在「平板 ↔ 外接屏」之间切换；长按 = 恢复键鼠→平板（安全网）；支持蓝牙鼠标与有线鼠标 |

## 状态

- ✅ 设计阶段文档齐全：PRD、技术架构设计（含 ADR）、UI 规范、开发计划与任务拆分、AI 协作开发规范。
- ✅ G1 硬件验证通过（参考机型 小米平板 6 Pro：DP Alt Mode，外接屏 `canHoldTasks=true`，扩展实测成功）。
- ✅ G2 构建骨架通过（三模块）。
- 🚧 M1 功能实现进行中：F1 / F2 / F3 主体已实现并构建通过，**待真机 G3 验收**。

## 技术栈

Kotlin + Jetpack Compose(Material3) · 多模块 Gradle · AGP 9.4.1 / 内置 Kotlin 2.2.10 / JDK 21 · compile/targetSdk 37 / minSdk 29 · Shizuku 13.1.5 · hidden-API stub。

## 构建

```bash
# 需要 JDK 21
cd lumen
./gradlew.bat :app:assembleDebug          # debug APK
./gradlew.bat :core:testDebugUnitTest    # 单元测试
./gradlew.bat :app:assembleRelease \
  -PlumenStorePassword=<pass> -PlumenKeyPassword=<pass> -PlumenKeyAlias=<alias>
```

## 文档

- 需求：[`docs/PRD.md`](../docs/PRD.md)
- 架构：[`docs/技术架构设计.md`](../docs/技术架构设计.md) · ADR：[`docs/adr/`](../docs/adr/)
- UI 规范：[`docs/设计规范-UI.md`](../docs/设计规范-UI.md)
- 开发计划：[`docs/开发计划与任务拆分.md`](../docs/开发计划与任务拆分.md)
- AI 协作规范：[`docs/AI协作开发规范.md`](../docs/AI协作开发规范.md) · [`AGENTS.md`](../AGENTS.md)
- 使用说明：[`docs/使用说明.md`](../docs/使用说明.md)
- 发布指南：[`docs/发布与仓库指南.md`](../docs/发布与仓库指南.md)
- 变更记录：[`CHANGELOG.md`](CHANGELOG.md)

## 目录结构

```
lumen/
├── app/            # Compose 外壳：MainActivity、HomeScreen、MirrorService、FloatingBallService
├── core/           # 纯 Java 平台层：display / input / shizuku / diag / shell / util
├── hidden-api-stub/# 隐藏系统 API 桩（compileOnly）
└── .github/workflows/android.yml  # CI：单测 + assembleDebug
```

## 免责声明

本项目仅供个人学习与自用；修改显示参数/输入路由存在一定风险（已内置 8 秒回滚与输入复位安全网，但仍请自行评估）。刷机/系统改动风险自负。
