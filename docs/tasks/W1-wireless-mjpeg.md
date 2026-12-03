# W1 · 无线投屏（MJPEG over HTTP）最小闭环

> 状态：**Done（2026-12-03 真机验证）** · 关联 ADR-0012

## 目标
把自建虚拟画布编码为 MJPEG，经局域网 HTTP 提供给接收端浏览器观看；UI 显示地址并可启停。

## Write scope
- `lumen/app/src/main/java/dev/lumen/screen/mirror/WirelessService.kt`（新增）
- `lumen/app/src/main/java/dev/lumen/screen/ui/HomeScreen.kt`（无线入口/状态）
- `lumen/app/src/main/AndroidManifest.xml`（`INTERNET`、前台服务 mediaProjection 类型）
- 不改 `hidden-api-stub/**`、`**/*.aidl`、`gradle/libs.versions.toml`。

## 实现要点
- 前台服务：MediaProjection → VirtualDisplay(canvasW/H/dpi) → Surface → ImageReader(RGBA_8888)。
- 逐帧 RGBA→Bitmap→JPEG；仅保留最新帧（丢帧保实时）。
- 内置极简 HTTP(ServerSocket)：`GET /` 返回 `multipart/x-mixed-replace` 持续推 JPEG；`/status` 返回 JSON(分辨率/帧率/客户端数)。
- 端口默认 8099；UI 显示 `http://<wlan-ip>:8099/`。

## 验证（DoD）
- `:app:assembleDebug` 通过；真机启动无线，`adb forward tcp:8099 tcp:8099` 后本机 `curl -s http://127.0.0.1:8099/status` 返回 JSON；`curl` 抓流前若干字节应含 JPEG `FFD8`。
- 截图：无线页显示地址与『运行中/帧数』。

## 验证记录（2026-12-03 真机）
- 投屏页点『无线投屏（局域网）』→ 整屏授权 → 服务启动。
- `adb forward tcp:8099 tcp:8099` 后：`GET /status` → `{"running":true,"width":2560,"height":1440,"dpi":360,"frames":20}`。
- `GET /` 响应首部 `--frame / Content-Type: image/jpeg / Content-Length:38137` 后紧接 `FFD8 FFE0 ... JFIF`（有效 JPEG）；持续推流。
- logcat：VirtualDisplay `lumen-wireless` ON，2560×1440，logicalId 13。
- 截图：builds/lumen_r11_wireless.png（显示『停止无线投屏』与地址）。
- UI 显示**真实局域网地址** `http://192.168.0.195:8099/`（与设备 `inet 192.168.0.195` 一致）并提供『复制地址』按钮；截图 builds/lumen_r12_wireless_ip.png。

## 非目标
- H.264/WebRTC（后续）、系统级 Miracast/Cast（ADR-0012 已否）。
