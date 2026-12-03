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

## 验证记录（2026-12-03 真机）
- 环境：Mi Monitor displayId=2、mirror 模式、canHostTasks=false。
- 操作：镜像页选『镜像同屏 / 画布=跟随外接屏』→ 系统录屏授权（整屏=分享 23046RP50C）→ 开始。
- 结果：UI 变『停止镜像』；dumpsys display 设备数 2→3，新增逻辑 id=7；logcat：Content Recording notifying MediaProjection of successful VirtualDisplay creation；display[name:lumen-canvas] layerStack=7；physicalDisp=lumen-canvas(virtual:dev.lumen.screen,10316,...) logicalId=7 newWidth=2560 newHeight=1440。
- 结论：路线 C（自建虚拟画布 → Presentation 投外接屏）在镜像模式下**可用**。截图 builds/lumen_r3_mirror_state.png。
- 画布分辨率可调（2026-12-03 复测）：选 1920×1080 → 启动 → dumpsys 设备数 3；logcat lumen-canvas newWidth=1920 newHeight=1080，预设高亮、镜像运行。截图 builds/lumen_r4_1080c.png。
  - 根因修复：surfaceChanged 原先用外接 Surface(2560×1440) resize 覆盖了画布，改为按 canvasW/H/dpi resize。
- 画布 DPI 可调（2026-12-03 复测）：镜像页新增『画布 DPI：跟随/240/320/480』；选 1920×1080 + DPI 240 → dumpsys DisplayDeviceInfo "lumen-canvas" 1920x1080 density 240，镜像运行。截图 builds/lumen_r5_dpi.png。
- 分辨率档扩充：跟随 / 2560×1440 / 1920×1080 / 1280×720。
- 单应用模式（2026-12-03 真机）：内容模式选『单应用』→ 系统『选择要分享的应用』挑一个应用 → dumpsys media_projection: contentToRecord=RECORD_CONTENT_TASK, taskId to mirror=678 (com.limelight.qiin), virtualDisplayId=12；lumen-canvas 2560×1440、设备数 3。证明按『单个应用(Task)』捕获并投到外接画布，而非整屏。截图 builds/lumen_r9_picker.png / builds/lumen_r9_single.png。
- 注：单应用目标应用由系统弹窗选择（Android 14 公共 API 不可预选）；「平板完全独立不镜像」仍需 canHostTasks/root-hook。

## 非目标
- 不实现『真独立单应用（外接屏跑独立 App）』（需 canHostTasks=true，走 E2/root hook）。
- 不做无线（P3）。