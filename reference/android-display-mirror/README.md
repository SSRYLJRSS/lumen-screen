# Android 投屏管理器：Mirror（简体中文汉化版）

> **本仓库是 [jqssun/android-display-mirror](https://github.com/jqssun/android-display-mirror) 的简体中文汉化版，只做了界面和文档的汉化，功能和代码与原项目完全一致。**
>
> - 原项目（上游）：<https://github.com/jqssun/android-display-mirror>
> - 遇到问题或想贡献代码，请前往原项目。

[![Stars](https://img.shields.io/github/stars/jqssun/android-display-mirror?label=stars&logo=GitHub)](https://github.com/jqssun/android-display-mirror/stargazers)
[![GitHub](https://img.shields.io/github/downloads/jqssun/android-display-mirror/total?label=GitHub&logo=GitHub)](https://github.com/jqssun/android-display-mirror/releases)
[![license](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://github.com/jqssun/android-display-mirror/blob/main/LICENSE)
[![build](https://img.shields.io/github/actions/workflow/status/jqssun/android-display-mirror/apk.yml?label=build)](https://github.com/jqssun/android-display-mirror/actions/workflows/apk.yml)
[![release](https://img.shields.io/github/v/release/jqssun/android-display-mirror)](https://github.com/jqssun/android-display-mirror/releases)

## 这是什么

**Mirror 是一款“投屏中枢”：它能把手机画面投到外接屏或虚拟屏幕上，并把 Android 自带的投屏能力向外扩展。** 它会创建虚拟屏幕，支持把画面投到：

- AirPlay 接收端（Apple tvOS、macOS 自带的接收器，或用 [AirPlay Server for Android](https://github.com/jqssun/android-airplay-server)、[UxPlay](https://github.com/FDH2/UxPlay) 做的第三方接收器）
- 通过 USB 主机模式连接的 [DisplayLink](https://www.synaptics.com/products/displaylink-graphics) 适配器
- [Moonlight](https://github.com/moonlight-stream)（[Nvidia GameStream](https://www.nvidia.com/en-us/support/gamestream/)）客户端，内置 [Sunshine](https://github.com/lizardbyte/sunshine) 服务器，还能远程反向操控

它可以和 [**Extend**](https://github.com/jqssun/android-display-extend) 搭配使用：把任意连接上的屏幕或接收设备变成第二块屏幕，在上面投屏并操控任意 App。也可以配合 [**AirPlay Server for Android**](https://github.com/jqssun/android-airplay-server) 或 [**Moonlight for Android**](https://github.com/moonlight-stream/moonlight-android)，创建一块常驻画中画的“虚拟屏”。

[<img height="48" alt="Get it on Google Play" src="https://jqssun.github.io/images/badges/google-play-store.svg">](https://play.google.com/store/apps/details?id=io.github.jqssun.displaymirror)
[<img height="48" alt="Get it on F-Droid" src="https://jqssun.github.io/images/badges/fdroid.svg">](https://f-droid.org/packages/io.github.jqssun.displaymirror)
[<img height="48" alt="Get it on GitHub" src="https://jqssun.github.io/images/badges/github.svg">](https://github.com/jqssun/android-display-mirror/releases/latest)

<video loop src='https://github.com/user-attachments/assets/99fef870-894a-4cc0-9cd3-d1ebff6cfbb1' alt="demo" width="1200" style="display: block; margin: auto;"></video>

## 怎么用

Mirror 不需要 Shizuku 就能创建虚拟屏幕并投屏。只有“远程输入”（用鼠标键盘控制被投屏的设备）才需要 Shizuku：用无线调试、USB 调试或 root 中的任意一种方式启用，并授权给本应用即可。详见 [Shizuku 文档](https://shizuku.rikka.app/guide/setup/)。

### 和 Extend 一起用

- **Mirror**：负责把画面“送”到屏幕上。
- **Extend**：负责决定这块屏上“运行什么、显示在哪里、输入怎么走”。
- 两者通过 Android 的 `DisplayManager` 接口自动连接，无需额外设置。

## 兼容性

- 任何 Android 8.0 及以上的设备（无需特权）
- （可选）同一局域网内的接收端（用于 AirPlay、Moonlight）
- （可选）USB 2.0 及以上（用于 DisplayLink）
- （可选）[Extend](https://github.com/jqssun/android-display-extend)：用来管理第二块屏幕
- （可选）[Shizuku](https://github.com/RikkaApps/Shizuku)：用来访问系统隐藏接口

## 功能

- 向外投屏：支持 AirPlay 2（新版）与 AirPlay 1（旧版），可投到 Apple 设备或第三方 AirPlay 接收器
- 向外串流：支持 Moonlight 串流与远程控制，内置 Sunshine 服务器
- DisplayLink USB 输出：通过 USB 2.0 或 3.0 主机模式
- 每个显示接收端都会注册为虚拟屏幕，其他应用可在其上启动界面
- 触控屏中转：把远程指针和键盘输入转发到被投屏的屏幕

| 功能 | 需要 Shizuku | 最低 API |
|---|:---:|:---:|
| AirPlay 投屏 | N | 26 (`MediaProjection.createVirtualDisplay`) <br> 34 (`MediaProjectionConfig.createConfigForDefaultDisplay`) |
| DisplayLink USB 输出 | N | 26 (`android.hardware.usb.host`) |
| Moonlight 视频串流 | N | 26 (`MediaCodec` H.264) <br> 28 (BT.709/BT.2020 色彩元数据) <br> 30 (`KEY_LOW_LATENCY`) |
| Moonlight H.265/HEVC 编码 | N | 29 (`MediaCodecInfo.isHardwareAccelerated`) |
| 音频采集（播放混音） | N | 29 (`AudioPlaybackCaptureConfiguration`) |
| 音频采集（远程混音） | O | 31 (`REMOTE_SUBMIX`) |
| 光标叠加层 | O | 26 (`TYPE_APPLICATION_OVERLAY`) |
| 远程设备输入 | R | 26 (`IInputManager.injectInputEvent`) |
| 带实时预览的触控屏中转 | R | 31 (`setFocusedRootTask`) <br> 34 (`focusTopTask`) |
| 自动匹配宽高比 | R | 26 (`IWindowManager.setForcedDisplaySize`) |
| 可信虚拟屏幕 | R | 33 (`VIRTUAL_DISPLAY_FLAG_TRUSTED`、`OWN_DISPLAY_GROUP`、`ALWAYS_UNLOCKED`、`TOUCH_FEEDBACK_DISABLED`) <br> 34 (`DEVICE_DISPLAY_GROUP`) |
| 非可信虚拟屏幕 | F | 26 (`MediaProjection.createVirtualDisplay`) |
| 应用镜像 | N | 26 (`ActivityOptions.setLaunchDisplayId`) <br> 29 (`ActivityManager.isActivityStartAllowedOnDisplay`) |
| 防止自动锁屏 | R | 26 (`WRITE_SECURE_SETTINGS`) |
| 关闭 USB 音频输出 | R | 26 (`IAudioService.setWiredDeviceConnectionState`) <br> 33 (`IAudioService.getDevicesForAttributes`) |
| 屏幕热插拔监听 | I | 26 (`DisplayManager.DisplayListener`) |

| 图例 | 含义 |
|---|---|
| R | 必需 |
| O | 可选 |
| F | 回退 |
| I | 继承 |
| N | 不使用 |

## 实现原理（简述）

原生串流服务器通过 JNI 桥接到 Android。Moonlight 这条路径把 [Sunshine](https://github.com/LizardByte/Sunshine) 编译到 Android 上，并对外暴露一个基于 [`MediaProjection`](https://developer.android.com/reference/android/media/projection/MediaProjection) 的视频源；Sunshine 自己负责 RTP 打包，[moonlight-common-c](https://github.com/moonlight-stream/moonlight-common-c) 提供 Limelight 协议头、RTSP 解析和 ENet UDP 控制传输。AirPlay 这条路径基于 [doubletake](https://github.com/omarroth/doubletake)，通过 [Go mobile](https://github.com/golang/mobile) 移植到 Android，并针对 Apple 设备和旧版 AirPlay 接收器做了修改。DisplayLink 这条路径使用 Android 的 USB 主机模式，配合用户自行导入的厂商驱动。

```mermaid
flowchart LR
    Android["Mirror"]
    Sunshine["Sunshine (C/JNI)<br/><small>Moonlight (RTSP + RTP)</small>"]
    Doubletake["doubletake (Go/JNI)<br/><small>RAOP + FairPlay + H.264</small>"]
    DL["DisplayLink (USB)<br/><small>USB 主机模式</small>"]
    Moonlight["Moonlight 客户端"]
    AppleSink["Apple 设备或第三方 AirPlay 接收器"]
    DLSink["USB 屏幕"]
    Android -- "VirtualDisplay" --> Sunshine --> Moonlight
    Android -- "VirtualDisplay" --> Doubletake --> AppleSink
    Android -- "VirtualDisplay" --> DL --> DLSink
```

原生 C/C++ 部分由 CMake 在 [`./app/src/main/cpp`](app/src/main/cpp) 下驱动构建，编译前必须先初始化子模块。AirPlay 依赖 [doubletake](https://github.com/omarroth/doubletake)（自定义绑定在 [`./doubletake`](doubletake/doubletake) 下），这个库需要先跑一遍 [`./build.sh`](build.sh) 编译；编译前请确保 `$PATH` 里有 `go`。

```bash
git submodule update --init --recursive
./build.sh && ./gradlew assembleDebug
```

想了解可复现构建的完整步骤，请参考 [CI](https://github.com/jqssun/android-display-mirror/blob/main/.github/workflows/apk.yml)。

## 致谢

- [LizardByte](https://github.com/LizardByte/Sunshine)：Sunshine 服务器
- [Moonlight Game Streaming Project](https://github.com/moonlight-stream/moonlight-common-c)：Moonlight 协议头
- [Omar Roth](https://github.com/omarroth/doubletake)：开源 AirPlay 发送端 `doubletake`
- [Tao Wen](https://github.com/taowen)：DisplayLink 厂商驱动的开源 Android 绑定
- [Xiph.Org Foundation](https://github.com/xiph/opus)：Opus 编解码器

---

声明：本项目与 Apple Inc.、Synaptics Inc. 均无关联。
