# 贡献指南 · Lumen（流明）

感谢参与！本项目为开源（**GPL-3.0**）的 Android 有线投屏工具。动工前请先读：

1. [`AGENTS.md`](AGENTS.md) —— 给编码 Agent / 贡献者的**常驻约束**（唯一必读）。
2. [`docs/AI协作开发规范.md`](docs/AI协作开发规范.md) —— 规格驱动开发、DoD、PR 门禁、测试矩阵。
3. [`docs/PRD.md`](docs/PRD.md) 与 [`docs/技术架构设计.md`](docs/技术架构设计.md) —— 需求与架构。

## 开发流程
- 规格先于实现：未读任务卡 + 对应 PRD/TAD 章节不写代码。
- 分支：trunk-based 轻量（`feat/<slug>` → PR → `main`）。
- 提交：Conventional Commits，scope 用逻辑包名（见规范 §8 / TAD §3）。
- PR 必须附构建 / 测试 / 真机 logcat（或截图）证据；缺项写"未验证 + 原因"。

## 红线（详见 AGENTS.md §5）
- 不改 AIDL 事务号、不提交密钥、不移除 GPL-3.0 头、不绕过 CI 失败、不伪造测试通过、不臆造 hidden-API。

## 许可证
贡献即同意以 **GPL-3.0** 授权。新增文件保留许可证头，不得移除上游（`jqssun/android-display-extend`）版权声明。
