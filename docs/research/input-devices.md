# 输入设备 → 显示 路由调研：蓝牙/有线鼠标「一键切换」可行性

> 场景：小米平板（HyperOS 4+，内置屏 2880×1800）经 **USB-C DP Alt Mode → 扩展坞 → HDMI** 接真实显示器（外接屏 **displayId = 1**），一套键鼠要在「平板主屏 display 0 ⇄ 外接屏 display 1」之间一键切换控制。
> 关联任务：`task-5`。相关上游代码：`android-display-extend/`（Java/Shizuku）。配套调研见 [`codebase-reuse.md`](codebase-reuse.md)、[`hyperos-features.md`](hyperos-features.md)、[`../00-调研总报告.md`](../00-调研总报告.md)。
> 记录时间：2026-11-06。本文只做机制/证据/方案分析，不含产品代码。

---

## 0. 结论速览（TL;DR）

1. **蓝牙鼠标可以「一键切换」到外接屏，且是本机日志里已经跑通的路径**。用 `IInputManager.addUniqueIdAssociationByDescriptor(descriptor, displayUniqueId)` 即可；蓝牙设备虽**没有物理端口**，但**有稳定的 `InputDevice.getDescriptor()`**，正好走 descriptor 这条最现代、覆盖 BT 的关联通道。
   - 本机实证：`Extend.log:88863 input routing updated: BT4.0 Mouse, 218398006437eaa42774f25d235b844dbda955e9`；`Extend(1).log:44805 input routing updated: BT5.0 Mouse, a9fe98d78ee674b10e61dcbec2a2e5e26a742b98`。
2. **有线 / 2.4G dongle 鼠标**同时有三种可用通道：descriptor（首选）、`inputPort`、`portAssociation`。有线优先 descriptor；`portAssociation` 只在「USB 物理口 → 物理显示口」且能拿到 `DisplayAddress.Physical.getPort()` 时才有意义。
3. **指针同一时刻只在一个屏**。做完显示关联后，该鼠标的指针与 `MotionEvent.getDisplayId()` 都落到目标屏；若目标屏上没有可接收的窗口，**指针会「消失」**（这正是 `restoreExternalInputToDefault()` 存在的理由）。无法让同一只物理鼠标同时驱动两块屏；要「两屏都能动」只能**一套键鼠绑一屏 + 另一套设备绑另一屏**，或改走**软件注入中继**。
4. **HyperOS/MIUI 在「设备-显示关联」这一层没有观察到白名单/拦截**：本机日志中 descriptor 关联**全部成功、零 SecurityException / 零 fallback**。但 MIUI 确实**改造了整条输入栈**（`MiInputDispatcher` 穿透机制、`InputManagerServiceStubImpl`、`MiuiDesktopModeCursorHandler` 桌面模式光标），并**限制 displayId 只认 0/1**（`DisplayModeDirectorImpl: Invalid displayId: 2`）。→ 目标屏一律用 **`DisplayInfo.uniqueId`** 关联，**绝不用数字 displayId**，才能绕开编号不稳定。
5. **推荐主方案**：枚举 `isExternalInputDevice` 设备 → 用户勾选「要一起切换的键鼠」→ 对每台设备 `remove+addUniqueIdAssociationByDescriptor(desc, String.valueOf(display.uniqueId))` → 任何异常/退出走 `restoreExternalInputToDefault()`。**降级方案**：无端口/厂商锁 descriptor 时，走静态端口映射（需系统分区、且仅触摸屏）→ `cmd input`（需厂商补丁）→ 最终兜底「软件中继」（自绘光标 + 相对位移中继 + `dispatchGesture`/`injectInputEvent`）。

---

## 1. 本地证据基线（先立事实，再谈方案）

### 1.1 上游代码事实（`android-display-extend/`）

| 位置 | 事实 |
|---|---|
| `app/src/main/java/io/github/jqssun/displayextend/job/InputRouting.java:44-103` | `bindInputToDisplay()`：**行 49-51 先判 `!PlatformCompat.isExternalInputDevice(inputDevice)` 直接 return**（能进入绑定逻辑者必为 external）；行 54-56 主路径 `removeUniqueIdAssociationByDescriptor(desc)` + `addUniqueIdAssociationByDescriptor(desc, String.valueOf(displayInfo.uniqueId))`；行 65-66 退 `inputPort` 版；行 76-78 退 `portAssociation`；行 87-98 记录 `input port fallback also failed` + `R.string.input_routing_limitation`。 |
| `InputRouting.java:18-42` | `getInputDeviceDescriptorToPortMap()`：调 `State.userService.dumpInput()`（= `dumpsys input`），解析 `Descriptor:` 与其后 `Location:` 行，生成 **descriptor → inputPort** 映射。 |
| `InputRouting.java:105-115` | `bindAllExternalInputToDisplay(displayId)`：遍历 `getInputDeviceIds()` 对每个 external 设备逐个绑定（「一键全绑」）。 |
| `InputRouting.java:122-159` | `restoreExternalInputToDefault()`：安全网，遍历 external 设备 `removeUniqueIdAssociationByDescriptor`，失败退 `removeUniqueIdAssociation(port)`；注释明说「防止失败启动把蓝牙鼠标/键盘路由到不可见屏导致**指针消失**」。 |
| `job/InputDeviceMonitor.java:15-55` | init 枚举设备打印 `found external input device: `；`onInputDeviceAdded` 若 `State.lastSingleAppDisplay>0` 自动 `BindInputToDisplay`（**热插拔自动绑定**）。 |
| `shizuku/UserService.java:63-66` | `dumpInput()` = `_exec("dumpsys","input")`，由 **Shizuku 的 shell 进程**执行后回传字符串。 |
| `PlatformCompat.java:14-46` | `isExternalInputDevice()`：SDK≥Q 直接 `device.isExternal()`；否则反射；反射失败按 `sources` 启发式（含 `SOURCE_TOUCHSCREEN`→false；含 `MOUSE/KEYBOARD/STYLUS/TOUCHPAD/TRACKBALL/DPAD/GAMEPAD/JOYSTICK` 之一→true）。 |
| `android-display-mirror/hidden-api-stub/.../android/hardware/input/IInputManager.java`（35 行） | AIDL 精确签名（见 §2.1）。**注意：不存在 `addDeviceUniqueIdAssociation`**。 |
| `PureBlackActivity.java:93-133 / 193-210` | **软件注入范式**：`_isExternalDevice(event)` 判定 → 按 `targetDisplay.getRotation()` 换算像素坐标 → `event.setLocation(x,y)` → `MotionEventHidden.setDisplayId(State.lastSingleAppDisplay)` → `injectInputEvent(event,0)`。 |
| `ManagedVirtualDisplayActivity.java:166-171` | 同上注入范式（坐标映射到虚拟屏）。 |
| `TouchpadActivity.setFocus(inputManager, displayId)` | `PureBlackActivity:139/145/149/153/162` 调用；`TouchpadActivity:563/784/853` 用 `service.setFocus(displayId)` + `dispatchGesture`（辅助功能手势注入通道）。 |

### 1.2 日志事实（`Extend.log` / `Extend(1).log`，共 40MB，可 grep）

- **蓝牙鼠标绑定成功（descriptor 主路径）**：
  - `Extend.log:87858 onInputDeviceAdded: Xiaomi Smart Pen Keyboard` → `:88211 binding device 29` → `:88265 input routing updated: Xiaomi Smart Pen Keyboard, 3f4f0a0c68c718fd76f19c014cd8417234053d2c`
  - `Extend.log:88267 onInputDeviceAdded: BT4.0 Mouse` → `:88493 binding device 30` → `:88863 input routing updated: BT4.0 Mouse, 218398006437eaa42774f25d235b844dbda955e9`
- **复现（BT5.0）**：`Extend(1).log:44772` pen、`:44805 BT5.0 Mouse, a9fe98d78ee674b10e61dcbec2a2e5e26a742b98`；另见 `:101670/:101702`、`:122093/:122127`。
- 计数：`input routing updated` 在 `Extend.log`=2 次、`Extend(1).log`=6 次；`failed to update input routing` / `input port fallback` / `input_routing_limitation` = **0 条** → 实际只走 descriptor 一级且成功。
- **无任何与 association 相关的 `SecurityException` / `Permission Denial`**（grep 结果为空）；调用方为 App 进程 `27133` / `12506`（uid 10316），经 Shizuku 转发。
- MIUI 改造输入栈的证据：
  - `MiInputDispatcher: Request penetrate ... on display 0` / `Start penetrate on display 0 for pid 4950` / `Mark penetrate state as gesture triggered, window type is GESTURE_LEFT` / `Remove penetrate state ... action is UP`（`Extend.log:85775-85776,85793-85794,85824-85825,86007` 等）。
  - `InputManagerServiceStubImpl: enter shouldInterceptRequestTransientBars`（`Extend.log` 21 次 / `Extend(1).log` 26 次）、`dump InputManagerServiceStubImpl`（8/3 次）、`Black And White App List From Cloud is null`。
  - `MiuiDesktopModeCursorHandler: updateSupportMouse mSupportMouse：true`（`Extend.log:6685` 起多次）。
- 显示号不稳定 / 只认 0/1：`DisplayModeDirectorImpl: Invalid displayId: 2, only 0 and 1 are supported`；WindowManager 里同时出现 `Display{#0 state=ON size=2880x1800 ROTATION_90}` 与 `Display{#2 state=ON size=2560x1440 ROTATION_0}`；内置屏 `DisplayDeviceInfo{"内置屏幕": uniqueId="local:4630947200012256898", ... type INTERNAL, address StablePhysical{id=..., port=130}}`（`Extend.log:28558`）。
- **日志里没有 `dumpsys input` 正文**（App 的 `dumpInput()` 结果未打印到 logcat），所以无法直接引用设备 `Descriptor→Location` 段；需真机另跑 `dumpsys input` 取证。

---

## 2. Q1：三个 API 的语义、适用场景与限制

### 2.1 AIDL 实证（`hidden-api-stub/.../IInputManager.java`，共 35 行）

```
addPortAssociation(String inputPort, int displayPort)
removePortAssociation(String inputPort)
addUniqueIdAssociation(String inputPort, String displayUniqueId)
removeUniqueIdAssociation(String inputPort)
addUniqueIdAssociationByPort(String inputPort, String displayUniqueId)   // 与上一行等价/新版命名
addUniqueIdAssociationByDescriptor(String inputDeviceDescriptor, String displayUniqueId)
removeUniqueIdAssociationByDescriptor(String inputDeviceDescriptor)
```

> ⚠️ 任务书里写的 **`addDeviceUniqueIdAssociation` 在 AIDL 中并不存在**——疑为把 `addUniqueIdAssociation`（按端口）记混。实际就是上面六/七个方法。

### 2.2 语义对比

| 方法 | 关联键 | 适用设备 | 是否需物理端口 | 权限 | 说明 / 限制 |
|---|---|---|---|---|---|
| **`addUniqueIdAssociationByDescriptor(descriptor, displayUniqueId)`** | 设备 **descriptor** | **任意**：蓝牙 / USB / 2.4G dongle / 虚拟设备 | **否** | `android.permission.ASSOCIATE_INPUT_DEVICE_TO_DISPLAY` | **Android 14(U)+ 新增**，是唯一天然覆盖蓝牙的通道；`descriptor` 由 `InputDevice.getDescriptor()` 取得，同一设备跨重连稳定（本机 BT 鼠标 descriptor 恒定）。**首选主路径**。 |
| `addUniqueIdAssociation(inputPort, displayUniqueId)` / `addUniqueIdAssociationByPort(...)` | **inputPort** | 有端口者（USB/物理外设） | **是** | 同上 | Android 15 起更名 `…ByPort`（CTS commit：*Update CTS to use InputManager#{add\|remove}UniqueIdAssociationByPort*，Bug 324075859）。**蓝牙无端口 → 不可用**；USB 断连/换口后端口名可能变化。 |
| `addPortAssociation(inputPort, displayPort)` | 输入端口 → **物理显示端口** | USB 物理设备 + 物理显示 | **是**（且需 `DisplayAddress.Physical.getPort()`） | 同上 | 最老的静态映射思路（对应系统级 `input-port-associations.xml`）；只对触摸类/有端口设备有意义，**鼠标一般不用**，仅作兜底。 |

**关键结论**
- **蓝牙(BT)设备**：只能走 `addUniqueIdAssociationByDescriptor`（因为它没有 `inputPort`）。这也是本机日志实际走的路径。
- **USB/有线设备**：三条都可能成功，优先 descriptor（不依赖端口名稳定）；退 `inputPort`；再退 `portAssociation`。
- **2.4G dongle**：对系统表现为一个 HID（通常带 USB 端口），一般同时具备 descriptor 与 port，descriptor 优先最稳。
- **display 参数必须是 `DisplayInfo.uniqueId`**（字符串，如 `local:4630947200012256898`），**不是**数字 displayId——见 §4/Q4 的 DisplayModeDirector 限制。
- **调用方**：Extend 通过 Shizuku 的 `app_process`（shell，uid 2000）持有 binder 调 `IInputManager`。本机实测该 ROM 放行（无 SecurityException）；**换 ROM/系统更新后需重新验证**是否仍授予 `ASSOCIATE_INPUT_DEVICE_TO_DISPLAY`。

---

## 3. Q2：蓝牙鼠标在 InputDevice 里算不算 external？

**算。蓝牙鼠标在本机被判定为 external。**

判定链（`PlatformCompat.isExternalInputDevice`，`PlatformCompat.java:14-46`）：
1. SDK ≥ Q 直接调用 `InputDevice.isExternal()`（系统计算值）；
2. 反射兜底取 `InputDevice.isExternal` 方法；
3. 再兜底按 `sources` 启发式：含 `SOURCE_TOUCHSCREEN` → **false**；否则含 `MOUSE/KEYBOARD/STYLUS/TOUCHPAD/TRACKBALL/DPAD/GAMEPAD/JOYSTICK` 之一 → **true**。

系统侧 `isExternal` 由 `InputReader` / `EventHub` 依据「该设备是否属于内建设备（内置总线/固定内屏）」判定；蓝牙、USB、2.4G 外设均非内建 → external。**判定看的是设备「归属/来源」，不是单一 source**；触摸屏有单独规则（连接外屏的触摸屏走端口映射，见 §4）。

**日志实证（最强）**：`InputRouting.bindInputToDisplay()` 第一步对 `!isExternal` 直接 return；而 `BT4.0 Mouse` / `BT5.0 Mouse` / `Xiaomi Smart Pen Keyboard` 都打印了 `input routing updated`（说明已进入绑定并成功）→ 它们在运行时 **`isExternal()==true`**。因此不需要针对蓝牙做任何「强制 external」的特判，现有 `PlatformCompat` 判据即可。

---

## 4. Q3：指针是否同一时刻只能在一屏？关联后 `MotionEvent.getDisplayId()` 去哪？

**结论：同一只物理指针设备，同一时刻只在一个 display 上有指针/投递事件。**

机制：
- AOSP `InputDispatcher` 按 **display** 组织焦点与窗口（`findTouchStateWindowAndDisplayLocked`，焦点按 display 分开；`notifyMotion(..., ui::LogicalDisplayId)` → 事件自带 `displayId`）。一个鼠标 = 一个 pointer 段，其事件流在当前关联屏上分发，`MotionEvent.getDisplayId()` 即为该屏。
- 关联后：该设备的 motion 事件被定向到**目标 display**（`display = 1` 外接屏）的窗口/焦点；指针图标也画在目标屏。AOSP `InputManager.getMouseCursorPosition(int displayId)` 明确「返回该 display 上的光标位置；**若没有光标、或现有光标不在该 displayId 上则返回 null**」——即**光标位置是按屏独立的，一只鼠标只有一个当前所在屏**。
- **指针会「消失」而非「复制」**：如果目标屏（如不可见/无窗口的虚拟屏）上没有任何可接收的 InputWindow，指针会消失——`restoreExternalInputToDefault()` 的注释（`InputRouting.java:122-159`）正是为此；AOSP 输入路由文档也写明「若指定了输入端口但当前无匹配屏，该设备被禁用」。
- scrcpy 侧的佐证：v3.3+ 「mouse pointer now correctly appears on a new virtual display」——**是「移动到」新屏**，不是两屏各一个。

**由此推出的可行/不可行**：
- ✅ 「一键把鼠标从 0 切到 1 / 从 1 切回 0」——完全可行（就是改关联）。
- ✅ 「键盘留 0 屏、鼠标去 1 屏」——可行，因为关联是**按设备**的（键盘、鼠标是两个独立 InputDevice/descriptor）。这正是必须做「**设备分组**」的原因（现有 `InputRouting` 是「全绑一个 display」，需升级为按设备勾选）。
- ❌ 「同一只鼠标一半在 0 屏一半在 1 屏」「一个物理指针同时操作两屏 UI」——原生不支持；只能靠**软件注入**伪造 `displayId` 到另一屏（`injectInputEvent` + `MotionEventHidden.setDisplayId`），但那样**原生指针仍只在一屏**，另一屏是「影子光标」。
- 跨屏边界自动切屏（鼠标移到 A 屏边缘就跳到 B 屏）：AOSP 无原生跨屏光标，需自研（软件中继 + 位置/焦点协调），属 F4 范畴的难点。

---

## 5. Q4：HyperOS/MIUI 是否有额外拦截或白名单？

**分两层看：**

### 5.1 「设备-显示关联」这一层：未见拦截
- 本机日志中 descriptor 关联 **成功率 100%**（见 §1.2），**无 SecurityException、无 fallback 记录**。说明该 HyperOS 版本对通过 Shizuku(shell) 调用 `addUniqueIdAssociationByDescriptor` **放行**。
- 无证据表明 MIUI 对「蓝牙鼠标绑到外接屏」设白名单；`ASSOCIATE_INPUT_DEVICE_TO_DISPLAY` 是标准系统权限，shell/priv 身份可用。

### 5.2 MIUI 改造了整条输入/显示栈：是风险面，需防
| 证据（文件:行 / 片段） | 含义 | 对方案的威胁 |
|---|---|---|
| `MiInputDispatcher: … penetrate … on display 0` / `Skip gesture window, because event action is POINTER_DOWN or HOVER`（`Extend.log:85775 等`） | MIUI 用自研 `MiInputDispatcher` 做「穿透/手势」分发，按 display 维度处理事件 | 是**行为差异**，非关联拦截；但鼠标 hover/DOWN 在穿透逻辑里被特殊对待，需实测拖动/点击是否异常 |
| `InputManagerServiceStubImpl: enter shouldInterceptRequestTransientBars` / `Black And White App List From Cloud is null` | MIUI 在 IMS 外层加了 Stub 层（可拦截请求、有云控名单） | **未来可能收紧**；关联调用路径随时可能被加白/加黑，需保留降级 |
| `MiuiDesktopModeCursorHandler: updateSupportMouse mSupportMouse：true` | MIUI **桌面模式有独立鼠标光标处理** | 进入「桌面模式/工作台」时，光标可能被 MIUI 接管，与关联冲突；建议切换前退出桌面模式或实测共存 |
| `DisplayModeDirectorImpl: Invalid displayId: 2, only 0 and 1 are supported` / `reconciled cast display from 2 to 0`（`00-调研总报告.md` §2） | **MIUI 只认 displayId 0/1**；第三方虚拟屏（≥2）被改号/隐藏，且不能承载 Activity | **必须用 `DisplayInfo.uniqueId` 关联**，绝不用数字 id；**真实 HDMI 外接屏 = display 1，安全**；若走虚拟屏（2）则关联目标屏本身可能不可见 → 指针消失 |
| `InputDispatcher: Ignoring request to set pointer capture mode to ABSOLUTE: window does not have focus` | 指针捕获在无焦点窗口被忽略 | 软件中继方案里「相对位移」需保证目标窗口有焦点，否则捕获失败 |
| `SecurityManagerService … isVirtualDisplayActive … should not intercept`（`00-调研总报告.md` §2） | 系统另有虚拟屏拦截钩子，当前放行 | 隐患开关，系统更新可能收紧 |

**判断**：短期内 `addUniqueIdAssociationByDescriptor` 可用且未被拦截；**长期/跨机型必须假设「可能被封」**，因此方案里必须内置 `restoreExternalInputToDefault()` 与软件中继降级。另可留意「开发者选项 → 关闭 MIUI 优化」这一老经验（StackOverflow 弱证据，谨慎），仅作排障手段，不作产品依赖。

---

## 6. Q5：可落地方案（主 + 备）

### 6.1 主方案：descriptor 关联 + 设备分组 + 用户勾选（推荐）

**能力目标**：一键把「用户勾选的这套键鼠」在 display 0 ⇄ display 1 之间迁移；支持蓝牙鼠标、有线鼠标、2.4G；支持「键盘去 A / 鼠标留 B」的设备分组；失败/退出安全复位。

**流程**
1. **枚举设备**：`InputManager.getInputDeviceIds()` → `getInputDevice(id)`；用 `PlatformCompat.isExternalInputDevice()` 过滤出外接设备；保留 `id`、`name`、`vendorId:productId`、`sources`、**`getDescriptor()`**、以及（可选）从 `dumpsys input` 解析出的 `inputPort`（`InputRouting.getInputDeviceDescriptorToPortMap()` / `UserService.dumpInput()`）。
2. **UI**：列出 external 设备（复选：☑蓝牙鼠标 ☑键盘 ☑有线鼠标），目标屏下拉（display 0 / display 1，用 `DisplayManager.getDisplays()` + 显示 `DisplayInfo.uniqueId`/name）。三个动作：`切到外接屏` / `切回主屏` / `全部复位`。可加「记住上次勾选」（`Pref`）。
3. **执行（每台选中设备，按级降级）**：
   ```
   desc = device.getDescriptor();  uid = String.valueOf(targetDisplay.getUniqueId());
   try { im.removeUniqueIdAssociationByDescriptor(desc);
         im.addUniqueIdAssociationByDescriptor(desc, uid);  /* 仅 descriptor，蓝牙唯一可用 */ }
   catch (Throwable t1) {
     port = descriptorToPort(desc);
     if (port != null) { im.removeUniqueIdAssociation(port); im.addUniqueIdAssociation(port, uid); }
     else throw t1;
   }
   catch (Throwable t2) {
     if (port != null && targetDisplay.address instanceof DisplayAddress.Physical)
        { im.removePortAssociation(port); im.addPortAssociation(port, ((DisplayAddress.Physical)targetDisplay.address).getPort()); }
   }
   ```
   逐台记录「用哪一级成功」，失败即停并回滚已改的设备。
4. **安全网（硬性）**：任何异常 / Activity `onStop`/`onDestroy` / USB 拔出 / 屏断开 → `InputRouting.restoreExternalInputToDefault()`。绝不能把蓝牙鼠标留在不可见屏导致「指针消失」。
5. **切换语义**：同一套键鼠同一时刻只绑一个 display；切换 = 先 `remove` 旧关联再加新关联（避免残留）。键盘、鼠标分别处理，天然支持分组。
6. **热插拔**：`InputDeviceMonitor` 逻辑保留——`onInputDeviceAdded` 时若当前处于「投屏到 display 1」状态，自动把新插入设备纳入绑定（或按用户勾选策略）。

**为什么蓝牙可行**：蓝牙无端口 → 只用第 1 级 descriptor；`getDescriptor()` 对 BT 稳定（本机 BT4/BT5 鼠标 descriptor 全程不变），且日志已证此级成功。

### 6.2 降级方案（按顺序）

1. **静态端口映射 `input-port-associations.xml`**（`/vendor/etc/…`）：仅「USB 物理口 + 物理显示口」且**官方文档明确「仅对触摸屏设备执行」**，对鼠标不适用；需系统分区写权限（root）。→ 只作为触摸屏投屏的辅助，不作为鼠标主路径。
2. **`cmd input` shell 命令**（`set-pointer-display-id <id>` / `associate <descriptor> <displayId>`）：等价于 descriptor 关联，但**需厂商给 `InputShellCommand.java` 打补丁**（原厂通常没有），可用 `dumpsys`/`cmd input help` 试探是否存在。
3. **软件中继（最通用兜底，规避所有系统限制）**：
   - 在目标屏画**自绘光标覆盖层**（`TYPE_APPLICATION_OVERLAY` 或目标 display 的悬浮窗），**隐藏/不管原生光标**；
   - 用 `injectInputEvent` + `MotionEventHidden.setDisplayId(targetDisplayId)` 做**点击/滚轮**（参考 `PureBlackActivity:93-133`、`ManagedVirtualDisplayActivity:166-171`、`SunshineMouse`）；
   - 相对位移：捕获源设备 motion → 按目标屏 `getRotation()`/缩放换算坐标 → `setLocation` 后注入；点击可用 `AccessibilityService.dispatchGesture()`（`TouchpadActivity.setFocus`+`dispatchGesture`）作为独立通道；
   - 限制：A14 上 **hover 事件无法被 pilfer**（BlissColabs 结论），悬停类交互需自绘处理；需保证目标窗口有焦点，否则指针捕获被忽略（见 §5.2 `InputDispatcher` 日志）。
4. **双设备双屏**：一套蓝牙鼠标绑 display 0、一套有线鼠标绑 display 1（关联按设备，互不干扰）——最省事，适合「两套外设」用户。

### 6.3 交互/状态机建议
- 悬浮球单击：在 `display 0 → display 1 → display 0` 间循环（调用主方案，目标为当前「非活动」屏）；长按：`restoreExternalInputToDefault()` 全复位；Toast 提示「键鼠已切到外接屏 / 已回主屏 / 已复位」。
- 切换前检测目标屏是否 `state==ON` 且能承载窗口（真实 HDMI=1 恒定可承载）；若检测到目标为虚拟屏(≥2) 或不可见，**拒绝切换并提示**，防指针消失。

---

## 7. 风险清单

| # | 风险 | 影响 | 缓解 | 证据 |
|---|---|---|---|---|
| R1 | HyperOS 未来收紧 `ASSOCIATE_INPUT_DEVICE_TO_DISPLAY` 或加 Stub 黑名单 | 主方案失效 | 保留软件中继降级；启动自检「能否成功关联一次」 | `InputManagerServiceStubImpl`、`Black And White App List From Cloud is null` |
| R2 | 关联到不可见/无窗口屏 → 指针消失 | 用户「鼠标不见了」 | 强制 `restoreExternalInputToDefault()`；切换前校验目标屏可承载 | `InputRouting.java:122-159` 注释；AOSP「无匹配屏则禁用设备」 |
| R3 | MIUI 桌面模式/工作台接管光标 | 关联后光标行为异常 | 切换前退出桌面模式或检测 `MiuiDesktopModeCursorHandler` 状态 | `Extend.log:6685 MiuiDesktopModeCursorHandler …` |
| R4 | 数字 displayId 不稳定（0/1 之外被拒） | 关联目标错屏/无效 | **统一用 `DisplayInfo.uniqueId`**；拒绝 displayId≥2 | `DisplayModeDirectorImpl: Invalid displayId: 2` |
| R5 | 蓝牙设备重连后 descriptor 变化（理论上按 identifier 稳定，但跨适配器/系统更新需验证） | 记住的关联失效 | 每次切换实时取 `getDescriptor()`，不硬编码；缓存仅作 UI | `Extend.log:88863` BT 鼠标 descriptor 恒定 |
| R6 | 同一物理鼠标无法跨屏 | F4 双屏共用体验受限 | 设备分组 / 双设备 / 软件中继影子光标 | §4；`codebase-reuse.md:155-163` |
| R7 | MIUI 穿透逻辑对 hover/POINTER_DOWN 特殊处理 | 拖动/点击偶发不灵 | 真机回归：拖动、滚轮、右键、hover | `MiInputDispatcher: Skip gesture window … POINTER_DOWN or HOVER` |

---

## 8. 明确结论

1. **蓝牙鼠标可以一键切换**：走 `IInputManager.addUniqueIdAssociationByDescriptor(device.getDescriptor(), String.valueOf(displayInfo.uniqueId))`，本机日志已证实成功（`Extend.log:88863`、`Extend(1).log:44805`），且被系统判为 external（`isExternal()` 为真）。
2. **有线/2.4G 鼠标同样可切**：descriptor 优先，`inputPort` → `portAssociation` 依次兜底；`addPortAssociation` 仅对「USB 物理口 + 物理显示口」有意义。
3. **不能同时控制两块屏**：一只鼠标只有一个光标、只在一个 `displayId` 上投递；跨屏需**按设备分组**（键盘/鼠标分别绑）、**双设备**或**软件注入中继**。
4. **HyperOS 未在关联层拦截，但改造了输入栈并限制 displayId 0/1**：目标屏一律用 `DisplayInfo.uniqueId`；必须内置 `restoreExternalInputToDefault()` 安全网与软件中继降级。
5. **实现要点**：按 descriptor 枚举 + 用户勾选设备 + 逐设备三级降级绑定 + 安全复位 + 悬浮球循环切换；蓝牙走 descriptor、无 port 时回退、绑定失败即复位。

---

## 9. 验证命令（真机取证，建议随交付附上）

```bash
# 设备清单：记录每个外接设备的 Descriptor / Location / UniqueId
adb shell dumpsys input | grep -E "Device [0-9]+:|Classes:|Path:|Descriptor:|Location:|ControllerNumber:|UniqueId:"
# 显示器端口与 uniqueId（DisplayDeviceInfo.address / uniqueId）
adb shell dumpsys display | grep -A3 "DisplayDeviceInfo"
adb shell dumpsys SurfaceFlinger --display-id
# 若厂商补丁存在，可直接试 shell 命令
adb shell cmd input help    # 看是否有 set-pointer-display-id / associate
# 关联后核对 logcat（AOSP InputManagerService + MIUI 层）
adb logcat -s InputManagerService InputDispatcher MiInputDispatcher Extend
```

---

## 10. 参考

- AOSP《输入路由》（端口关联、`input-port-associations.xml`、仅触摸屏、`EVIOCGPHYS`）：<https://source.android.com/docs/core/display/multi_display/input-routing>
- AOSP `InputManager.getMouseCursorPosition(displayId)`（光标按屏独立，非该屏返回 null）：<https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/hardware/input/InputManager.java>
- CTS `InputDeviceAssociationByDescriptor` / `addUniqueIdAssociationByPort` 更名（Bug 324075859）：<https://android.googlesource.com/platform/cts/>
- BlissColabs《A14 Physical Pointer Routing》（descriptor 关联、`cmd input` 补丁、软件中继）：<https://docs.blisscolabs.dev/applications/smartdockdfc/input_routing_a14/>
- scrcpy PR #6009 / v3.3（Android 15+ 鼠标指针随关联出现在新虚拟屏）：<https://github.com/Genymobile/scrcpy/pull/6009>
- `dumpsys input` 设备段格式（`Classes/Path/Descriptor/Location/UniqueId`）：<https://developer.android.google.cn/tools/dumpsys>
- 本仓库：`android-display-extend/.../job/InputRouting.java`、`job/InputDeviceMonitor.java`、`shizuku/UserService.java`、`PlatformCompat.java`；`docs/00-调研总报告.md` §2；`docs/research/codebase-reuse.md`、`docs/research/hyperos-features.md`。

> 许可：本文件受项目 GPL-3.0 许可约束；引用的外部资料版权归各自原作者。
