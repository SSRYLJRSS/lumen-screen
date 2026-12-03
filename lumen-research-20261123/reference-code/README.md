# 参考源码摘录（GPL-3.0）

以下代码来自公开开源项目，仅作学习/集成参考；版权归原作者，遵循 GPL-3.0。

- `extend/`：jqssun/android-display-extend（GPL-3.0）关键实现
  - `CreateVirtualDisplay.java`：Shizuku + `VirtualDisplayConfig` + `IDisplayManager.createVirtualDisplay`
  - `ManagedVirtualDisplayActivity.java`：外接屏上承载虚拟屏 + 触摸注入
  - `PresentManagedVirtualDisplay.java`：创建 managed virtual display 的入口
  - `AndroidManifest.xml`：权限/flags 参考
- `mirror/`：jqssun/android-display-mirror（GPL-3.0）关键实现
  - `ProjectionService.java`：MediaProjection 生命周期/`registerCallback`
  - `job/CreateVirtualDisplay.java`：projection=null trusted 虚拟屏
  - `SunshineServer.java` / `ProjectViaSunshine.java` / `AirPlayService.java`：Moonlight/Sunshine/AirPlay 参考
  - `AndroidManifest.xml`：`INTERNET`/`ACCESS_LOCAL_NETWORK`/`RECORD_AUDIO` 权限参考

完整源码：
- https://github.com/jqssun/android-display-extend
- https://github.com/jqssun/android-display-mirror
