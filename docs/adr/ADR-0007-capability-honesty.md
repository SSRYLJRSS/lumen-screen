# ADR-0007 · 能力承诺坦诚降级

- **状态**：Accepted（2026-11-06）
- **背景**：评审认定三处能力被高估：①音频无公共全局媒体路由 API，`setCommunicationDevice` 仅通信；②F3 是"整设备路由"非跨屏无缝，镜像模式下切换无意义；③"扩展桌面"未定义，HyperOS 是否支持 DeX 式多窗口/freeform 未知。
- **决策**：
  - 音频：**可靠档 = "跟随系统默认(外接)" + "静音"**；"改回平板" 用 hidden `IAudioService.setOutputDevice`，标 **best-effort**，UI 明示可能不生效。
  - F3：**整机键鼠切换、仅扩展/单应用模式启用**；镜像模式不提供；模式切换/断连强制 `restoreExternalInputToDefault()`。
  - "扩展桌面" 定义为 **单应用/全屏投到 displayId=1 + 主屏独立**；DeX 式多窗口桌面列 P2 并标"待实测 freeform/desktop mode"。
- **后果**：PRD/UI 文案据此如实表述，避免过度承诺。
