# Android 投屏增强工具：Extend（简体中文汉化版）

> **本仓库是 [jqssun/android-display-extend](https://github.com/jqssun/android-display-extend) 的简体中文汉化版，只做了界面和文档的汉化，功能和代码与原项目完全一致。**
>
> - 原项目（上游）：<https://github.com/jqssun/android-display-extend>
> - 遇到问题或想贡献代码，请前往原项目。

[![Stars](https://img.shields.io/github/stars/jqssun/android-display-extend?label=stars&logo=GitHub)](https://github.com/jqssun/android-display-extend/stargazers)
[![GitHub](https://img.shields.io/github/downloads/jqssun/android-display-extend/total?label=GitHub&logo=GitHub)](https://github.com/jqssun/android-display-extend/releases)
[![license](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://github.com/jqssun/android-display-extend/blob/main/LICENSE)
[![build](https://img.shields.io/github/actions/workflow/status/jqssun/android-display-extend/apk.yml?label=build)](https://github.com/jqssun/android-display-extend/actions/workflows/apk.yml)
[![release](https://img.shields.io/github/v/release/jqssun/android-display-extend)](https://github.com/jqssun/android-display-extend/releases)

## 这是什么

**Extend 是一款把手机画面投到外接屏、电视或虚拟屏幕上，并在上面像电脑一样操作的工具。**

投上去之后，你可以：

- 在外接屏上全屏打开任意 App；
- 用鼠标、键盘、触控板或手柄来操作；
- 单独调整这块屏的分辨率、缩放、DPI 和方向。

它相当于给 Android 补上了类似 [三星 DeX](https://www.samsung.com/us/apps/dex/)、[摩托罗拉 Smart Connect（原 Ready For）](https://www.motorola.com/we/en/motoverse/smart-connect)、荣耀投屏那样的“桌面模式”，是一个开源、免费、功能更全的替代方案。

它可以单独使用，也可以配合 [**Mirror**](https://github.com/jqssun/android-display-mirror) 一起用。

[<img height="48" alt="Get it on Google Play" src="https://jqssun.github.io/images/badges/google-play-store.svg">](https://play.google.com/store/apps/details?id=io.github.jqssun.displayextend)
[<img height="48" alt="Get it on F-Droid" src="https://jqssun.github.io/images/badges/fdroid.svg">](https://f-droid.org/packages/io.github.jqssun.displayextend)
[<img height="48" alt="Get it on GitHub" src="https://jqssun.github.io/images/badges/github.svg">](https://github.com/jqssun/android-display-extend/releases/latest)

<video loop src='https://github.com/user-attachments/assets/6aa99e29-67cf-4043-99f4-00be456c48f6' alt="demo" width="1200" style="display: block; margin: auto;"></video>

## 怎么用

不装 Shizuku 也能用，但功能不完整，也不在官方支持范围内。想用全部功能，需要安装 Shizuku：用无线调试、USB 调试或 root 中的任意一种方式启用，然后授权给本应用即可。详见 [Shizuku 文档](https://shizuku.rikka.app/guide/setup/)。

### 和 Mirror 一起用

- **Extend**：负责“管理”外接屏——在屏上开 App、调整参数、接管鼠标键盘。
- **Mirror**：负责“投”出画面——把内容送到 AirPlay、DisplayLink、Moonlight 等设备或虚拟屏幕上。
- 两者会自动配合：手机插上外接屏时，Extend 能直接识别；对于 Android 自己认不出的屏幕，Mirror 会把它注册成虚拟屏幕，Extend 同样能识别，无需额外设置。

## 兼容性

- 任何 Android 8.0 及以上的设备（无需特权）
- 一块外接屏（通过 [USB-C 上的 DisplayPort](https://www.displayport.org/displayport-over-usb-c/)、[无线投屏 Miracast](https://www.android.com/articles/connect-phone-to-tv/)、[Google Cast](https://www.android.com/better-together/google-cast/)、[三星 SmartView](https://www.samsung.com/us/support/owners/app/smart-view)，或[任意屏幕共享 App](https://developer.android.com/about/versions/14/features/app-screen-sharing) 连接）
- （可选）[Mirror](https://github.com/jqssun/android-display-mirror/releases/latest)：当你用 AirPlay、[DisplayLink](https://www.synaptics.com/products/displaylink-graphics)、[Moonlight](https://github.com/moonlight-stream)/[Sunshine](https://github.com/lizardbyte/sunshine)（[Nvidia GameStream](https://www.nvidia.com/en-us/support/gamestream/)）投屏时，用来创建虚拟屏幕
- （可选）[Shizuku](https://github.com/RikkaApps/Shizuku/releases/latest)：用来访问系统隐藏接口

## 功能

- 在任意外接屏上全屏打开任意 App
- 自由调整任意屏幕的分辨率、缩放比例、DPI 和方向
- 一键把某块屏的设置恢复为系统默认
- 内置触控板和键盘，用来操控外接屏
- 触控板支持多点触控、旋转和“仅数位板”模式
- 把指定的键盘、鼠标、手柄单独路由到某块屏
- 外接屏上也能使用返回键和主页键
- 关掉手机自带屏幕，只保留外接屏工作
- 老版本 Android 上也能用的“托管虚拟屏幕”模式，可自定义键盘路由和窗口行为

| 功能 | Shizuku | 无障碍 | 最低 API |
|---|:---:|:---:|:---:|
| 更改分辨率 | R | N | 26 |
| 更改 DPI | R | N | 26 |
| 更改方向 | R | N | 26 |
| 更改模式（帧率） | R | N | 26 |
| 绑定输入设备 | R | N | 26（基础）<br>29（外部设备检测） |
| 托管虚拟屏幕 | O | N | 26（基础）<br>33（`TRUSTED` 或 `OWN_DISPLAY_GROUP`）<br>34（`DEVICE_DISPLAY_GROUP`） |
| 屏幕键盘路由 | R | N | 30（`DisplayImePolicyCompat`） |
| 屏幕触控板叠加层 | R | R | 26（`TYPE_ACCESSIBILITY_OVERLAY`）<br>30（`getWindowsOnAllDisplays`） |
| 悬浮按钮 | O | F | 26（`TYPE_APPLICATION_OVERLAY` 与 `SYSTEM_ALERT_WINDOW`） |
| 关闭手机自带屏幕 | R | N | 26（`SurfaceControl.setDisplayPowerMode`）<br>35（`IDisplayManager.requestDisplayPower`） |
| 物理按键路由 | R | N | 26 |
| 屏幕热插拔监听 | I | N | 26 |
| 输入设备热插拔监听 | I | N | 26 |

| 图例 | 含义 |
|---|---|
| R | 必需 |
| O | 可选 |
| F | 回退 |
| I | 继承 |
| N | 不使用 |

## 实现原理（简述）

本应用通过 Shizuku 直接调用 Android 系统内部的 `IWindowManager`、`IDisplayManager` 和 `IInputManager` 服务。单块屏幕的设置通过 `setForcedDisplaySize`、`setForcedDisplayDensityForUser`、`freezeDisplayRotation`、`setDisplayImePolicy` 等接口完成；输入路由则通过 `IInputManager` 把输入设备与指定屏幕绑定。整个过程不需要改系统，也不用 root。

```mermaid
flowchart LR
    Extend["Extend（经 Shizuku）"]
    WM["IWindowManager<br/>IDisplayManager<br/>IInputManager"]
    Displays["所有已连接的屏幕<br/><small>（物理 + 虚拟）</small>"]
    Extend --> WM --> Displays
```

想自己编译出可复现的安装包，请参考 [CI 配置](https://github.com/jqssun/android-display-extend/blob/main/.github/workflows/apk.yml)。

## 致谢

- [Braden Farmer](https://github.com/farmerbb/SecondScreen)：在 `SecondScreen` 中对 `IWindowManager` 接口的使用
- [Tao Wen](https://github.com/taowen)：在 `connect-screen` 中对 `IDisplayManager` 接口的使用
- [Genymobile](https://github.com/Genymobile/scrcpy)：在 `scrcpy` 中对 `SurfaceControl` 接口的使用
