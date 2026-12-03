# ADR-0012 · 无线投屏技术选型（Route W）

> 状态：Proposed · 2026-12-03 · 关联 ADR-0011（自建虚拟屏路线 C）

## 背景
目标要求支持『无线投屏（像投到电视一样）』。需要在不依赖专用硬件的条件下提供可验证的无线能力。

## 只读探测（2026-12-03 真机 liuqin）
- `pm list features`：有 `android.hardware.wifi`、`android.hardware.wifi.direct`、小米 `xiaomi.hardware.p2p_160m/165chan`。
- `dumpsys media_router`：`mRouteTypes=0x0`，`routes=[]`，Cast provider `com.google.android.gms/.cast...` **`<no routes>`**；MediaRouter2 `no router records`。
- `settings get global wifi_display_on` = `0`，无已保存无线显示设备。
- 服务：`media_router`、`wifip2p`、`MiuiWifiService`、`MultiWifiP2pService`（Xiaomi 私有，hidden）。
- 结论：第三方 App 无法通过公开 API 触发系统级 Miracast/Cast 到电视；小米无线显示走 vendor hidden 服务（需 root/hook）。

## 决策（Route W1，首选）
App 端**自建编码流 + 局域网 HTTP 接收端**：
- 复用路线 C 的虚拟画布（VirtualDisplay），输出 Surface 到 `ImageReader`；
- RGBA 帧 → JPEG（`Bitmap.compress`）→ 以 `multipart/x-mixed-replace`（MJPEG）在 `http://<平板IP>:<port>/` 提供；
- 接收端（电视/手机/PC 浏览器）打开该地址即可观看；UI 展示二维码/地址。
- 后续可升级 H.264(MediaCodec)/WebRTC 降带宽、降延迟。

## 理由
- 无需 TV 侧 Miracast/Cast 硬件协议，**可在无电视环境用本机 curl/浏览器自测**（可验证）。
- 跨平台通用（任意能开网页的设备）；不与厂商 hidden 服务绑定，不需 root。
- 与『自建虚拟画布』天然契合：编码源就是我们的 canvas，分辨率/DPI 沿用。

## 被否方案
- **系统级 Miracast（Wi-Fi Display）**：无第三方公开 API；MediaRouter 无路由；vendor p2p 服务 hidden 且需 root。
- **Google Cast（Chromecast）**：需 GMS + Cast receiver，且面向媒体而非任意虚拟画布镜像。
- **vendor MiuiWifiService hook**：需 root + 版本脆弱，不作主路径。

## 影响 / 限制
- 非『系统 Cast 到电视』；需接收端主动打开地址（体验略逊于原生投屏）。
- MJPEG 带宽较高，先求可用；后续换 H.264。
- 需 `INTERNET` 权限与前台服务（`mediaProjection` 类型）。
