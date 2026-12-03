# 任务卡 F5 · 路线C MVP：自建虚拟画布 → Presentation 投外接屏（镜像）

- 状态：Ready（规格先于实现）
- 依赖：ADR-0011（Proposed）；Phase 0 已完成只读部分（E1 负结果、E-refresh 负结果、canHostTasks=false）
- 目标：让 App 在**镜像模式**下稳定「投屏可用」，且**分辨率/刷新/DPI 由自建虚拟画布可调**，不依赖物理 id2 模式、不崩溃、不假成功。

## 背景事实
- 外接屏 id2：canHostTasks=false、FLAG_PRESENTATION=true。→ 不能 launch Activity，但可显示 Presentation。
- 物理 id2 模式改不动（实测）→ F1 参数只能作用于自建虚拟画布。
- 现有 MirrorService 已实现 MediaProjection→Presentation(VirtualDisplay AUTO_MIRROR→SurfaceView)。

## 范围（write scope，仅允许改这些）
- lumen/app/src/main/java/dev/lumen/screen/mirror/MirrorService.kt
- lumen/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt
- lumen/core/src/main/java/dev/lumen/core/display/DisplayRepository.java（如需读回/能力探测）
- 可选新增 lumen/core/src/main/java/dev/lumen/core/display/VirtualCanvasConfig.java（纯 Java，GPL 头）
- 不改：hidden-api-stub/**、**/*.aidl、libs.versions.toml、LICENSE

## 实现要点
1. MirrorService 接收 extras：width/height/refreshHz/dpi（缺省=外接屏 real metrics）。
2. 用 VirtualDisplayConfig（targetSdk37）设置 setRequestedRefreshRate + 宽高 + density，flags 用 AUTO_MIRROR（镜像）；Surface=Presentation 内 SurfaceView。
3. 参数变更 = 重建 VirtualDisplay（8 秒确认 + 超时回滚；回读 active/尺寸校验；失败明确报错，不假成功）。
4. 错误处理：display 不存在 / 无 FLAG_PRESENTATION / 创建失败 → 友好中文提示 + 不停留在黑屏。
5. UI：HomeTab 的『镜像』主按钮使用当前选择的画布参数启动；DisplayTab 的分辨率/刷新/DPI 作用于画布；无法真扩展时『扩展』置灰 + 说明。

## 验收（真机，附 logcat/截图）
- 镜像投屏成功显示在外接屏；改画布分辨率/刷新后画面尺寸变化且不崩溃；关闭/断连恢复；错误态有明确提示。
- 构建：lumen 下 ./gradlew.bat :app:assembleDebug 成功。

## 非目标
- 不实现『真独立单应用（外接屏跑独立 App）』（需 canHostTasks=true，走 E2/root hook）。
- 不做无线（P3）。