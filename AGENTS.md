# 项目协作规则

本文件适用于整个仓库。遵循用户当前明确指示和适用的就近规则。使用中文交流，优先保证正确性，尽量缩小改动范围，保留无关修改。

## 提交与验证

- 动手前核对需求与相关实现。提交前执行与改动相关的检查，涉及界面或资源时运行 Android Lint。
- 界面工作先读[界面工作流](conventions/ui-workflow.md)。需求以入库的编号清单为准，设计基准以可执行规格入库，视觉验收须有设备截图。
- 提交使用 Conventional Commits 风格和中文摘要，每个提交聚焦一个目的。PR 写明目的、已执行的检查和关联问题。涉及布局、颜色、图标或交互时附设备截图，说明设备或 API 级别。
- 本地 SDK 配置、构建产物、设备文件及新增密钥、令牌和账户凭据留在本机。

## 按任务阅读

| 任务 | 入口 |
| --- | --- |
| 查询当前功能要求、设计基准、验收或历史决策 | [项目文档索引](docs/README.md) |
| 修改、构建或测试 Android | [Android 开发指南](docs/android-development.md) |
| 界面设计、视觉对齐或多轮 UI 修复 | [界面工作流](conventions/ui-workflow.md) |
| 新增或修改横向滚动标签、筛选条、列表及表格 | [横向滚动与边缘渐隐](conventions/ui-workflow.md#七横向滚动与边缘渐隐) |
| 修改无边框或无背景按钮 | [按钮视觉对齐](conventions/ui-workflow.md#六无边框--无背景按钮的视觉对齐) |
| 修改或构建 HarmonyOS | [HarmonyOS 开发指南](HarmonyOS/README.md) |
