<!-- 提交前请对照 AGENTS.md / docs/AI协作开发规范.md §12 门禁 -->

## 变更摘要

<!-- 一句话说明做了什么、为什么（关联任务卡 T-xxx / Issue #） -->

- 任务卡/Issue：
- 模块 scope：`app | core-* | hidden-api-stub | ci | docs`

## 影响面

- [ ] 涉及系统层（display / input / shizuku / overlay）
- [ ] 涉及 AIDL 契约（事务号是否只追加、未重排？）
- [ ] 涉及 hidden-API 桩（是否附 dumpsys/javap/logcat 证据？）

## 证据（必填，缺项写"未验证 + 原因"）

- 构建：`./gradlew <module>:assembleDebug` → 结尾输出
- 测试：命令 + 通过/失败计数
- 系统层：真机 logcat 片段（含关键调用行）或截图
- 风格：`spotlessCheck` + `detekt` 结果

## 安全网 / 防砖

- [ ] 输入/显示异常与断连路径有 `restoreExternalInputToDefault()` 类复位
- [ ] 改分辨率/DPI 走「8 秒确认 + 超时自动回滚」

## 红线自查

- [ ] 未改 AIDL 事务号、未删/重排 AIDL 方法
- [ ] 未提交 `local.properties` / keystore / 密钥
- [ ] 未移除 GPL-3.0 许可证头与上游声明
- [ ] 未删测试 / `continue-on-error` / 关 lint
- [ ] 未伪造"已真机验证"证据
- [ ] 无大范围无关重构夹带
