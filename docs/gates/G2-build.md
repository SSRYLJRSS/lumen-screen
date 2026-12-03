# G2 · 构建骨架 — 通过记录（2026-11-06）

**结论：✅ G2 PASS** —— Lumen 真实工程骨架（Kotlin + Compose）首次 `assembleDebug` 成功。

## 1. 工程位置与结构
- 工程根：`lumen/`（独立多模块工程，非 in-place fork；符合 ADR-0002/0003）。
- 模块：
  - `:app` —— Android 应用，Kotlin + Jetpack Compose(Material3)，包 `dev.lumen.screen`。
  - `:core` —— Android library，纯 Java 平台层，包 `dev.lumen.core`（`DisplayRepository` / `AppRepository` / `LaunchOnDisplay` / `shell.RootShell`）。
  - `:hidden-api-stub` —— compileOnly 桩模块占位（包 `dev.lumen.hiddenapistub`）。

## 2. 版本矩阵（实测可构建）
| 组件 | 版本 |
|---|---|
| Gradle wrapper | 9.8.1（复用 `android-display-extend/gradlew`，`-p lumen`） |
| AGP | 9.4.1 |
| Kotlin（AGP 内置） | 2.2.10 |
| Compose 编译器插件 | org.jetbrains.kotlin.plugin.compose **2.2.10** |
| Compose BOM | 2026.09.00 |
| activity-compose | 1.13.0 |
| lifecycle-runtime-compose | 2.11.0 |
| core-ktx | 1.19.1 |
| compileSdk / targetSdk / minSdk | 37 / 37 / 29 |
| JDK | 21.0.13，JVM target 17 |

## 3. 构建命令（真实可跑）
```bat
android-display-extend\gradlew.bat -p lumen :app:assembleDebug --console=plain
```
结果：`BUILD SUCCESSFUL`；产物 `lumen/app/build/outputs/apk/debug/app-debug.apk`（约 28.3 MB，debug 签名，含 Compose 运行时）。

## 4. 关键坑（务必遵守）
1. **AGP 9 内置 Kotlin**：不要再 apply `org.jetbrains.kotlin.android`，否则报
   `Cannot add extension with name 'kotlin', as there is an extension already registered with that name.`
   —— 直接省略该插件；`kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }` 由 AGP 的 kotlin 扩展提供。
2. **`Display.getUniqueId()` 是 @hide**（非公开 SDK），Java 侧编译报“找不到符号”→ 不要直接调用；唯一 ID 需通过 `dumpsys display` 或 Shizuku/hidden-API 获取（M1 用）。
3. Compose 依赖首次需联网下载（本机 `~/.gradle` 无 compose 缓存，但 `dl.google.com` 可达，HTTP 200）。

## 5. 下一步（M1 起）
把 `:core` 的 Shizuku/hidden-API 层、`CreateVirtualDisplay`/输入路由等从 `android-display-extend` vendor 进来；F1 分辨率/DPI/刷新/方向、F3 悬浮窗与键鼠绑定逐步接入。
