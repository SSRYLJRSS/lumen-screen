# Lumen 探针 Demo · 使用说明（v0.1）

> 目的：在真机上**自动采集**显示/root/canHostTasks 数据，并**实测**「能否把 App 启动到外接显示器」（决定扩展 / F2 是否可行）。
> 这不是正式 Lumen App，只是一次性验证工具。包名 `dev.lumen.demo`，debug 签名，直接安装。

## 安装
1. 把 `Lumen-探针-demo-v0.1.apk`（2.5 MB）拷到平板（MT 文件管理器 / U 盘 / 微信文件传输均可）。
2. 点击安装，允许「未知来源/安装未知应用」。
3. 打开应用「Lumen 探针」。**首次会自动弹 root 授权，请点「允许」**（Magisk/授权管理里勾选记住）。

## 四个按钮
- **① 自动采集**：读出型号、系统、root 是否可用、`DisplayManager` 枚举的全部屏幕，并用 root 解析 `dumpsys display` 的 `canHostTasks`（每个屏幕能否承载 App），最后判定外接屏 displayId。
- **② 在外接屏打开测试页（am --display，需 root）**：用 root 执行 `am start --display <外接屏id> -n dev.lumen.demo/.DemoTargetActivity`。→ 若显示器出现蓝色「Lumen 测试页」且平板主屏仍能独立操作 = **扩展可行**；若返回 `cannot host tasks` = **当前不可扩展（只能镜像）**。
- **③ 在主屏打开测试页（对照）**：确认测试页本身正常。
- **④ 结束测试页 / 关闭 Demo**：`am force-stop` 关闭。

## 需要回传的信息
- 「①自动采集」结果的**截图**（或长按复制文本）。
- 「②在外接屏打开测试页」的结果文字 + 显示器上是否出现蓝色页面（拍照即可）。

## 说明 / 风险
- 全部通过 `su -c` 执行系统命令，**不改系统设置、不写分区**，可反复运行。
- 仅读取显示信息 + 尝试启动本 App 的一个测试 Activity，无破坏性。
- 测试页可在屏幕上点一下关闭；或点「④」经 root 强制结束。
