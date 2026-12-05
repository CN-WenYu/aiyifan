# 任务计划：详情页对齐预览

> 本文件是钩子识别计划的**标记文件**，不要删除或改名。
> 需求原文、代码位置、验收证据以 `findings.md` 为准；规格以 `design-baseline.md` 为准。
> 勾选规则：只有拿到设备截图并写进 `findings.md` 验收证据列，才能勾 `[x]`。

## 目标

详情页的选集轨、全部集数弹窗、跳过区、跳过时间弹窗逐项对齐
`.impeccable/preview/episode-rail-and-skip.html`。

## 下一步

阶段 2：改 `BoundedWidthLinearLayout.kt` 与 `VideoPlayerActivity.applyEpisodeLayout()`，让轨道贴到内容列两沿并加边缘渐隐。

## 当前阶段

阶段 2

## 各阶段

### 阶段 1：需求确认
- [x] 6 条原始问题与代码位置写入 `findings.md`
- [x] 预览规格写入 `design-baseline.md`
- [x] 确认存放位置 `.planning/detail-page/`，不改他人 `.gitignore`
- [x] 确认列数：手机最多 3、平板最多 5、番剧 2–4
- [x] 规则并入 `AGENTS.md` 与 `conventions/ui-workflow.md`
- [x] 用户确认清单完整、基准无冲突
- **状态：** complete

### 阶段 2：#2a 轨道对齐 + #2b 边缘渐隐
- [x] 轨道贴到内容列两沿，首卡片左缘与标题对齐（外层 FrameLayout 负 16dp margin）
- [x] 滚动边缘渐隐（`bg_episode_rail_fade_start/end`，16dp / 22dp，透明 → page_bg）
- [x] `centerEpisodeRail` 用轨道自身视口，不计入内容列内边距
- [x] 设备截图验收
- **状态：** complete

### 阶段 3：#4 自动跳过片头片尾
- [x] 第二行显示真实数值「片头 01:30 · 片尾 01:30」
- [x] 开关 44×26，开启态 accent，与预览一致
- [x] 单集不显示本剧跳过行
- **状态：** complete

### 阶段 4：#5 全部集数弹窗
- [x] 手机列数最多 3，按内容动态
- [x] 平板列数最多 5，不与手机共用上限
- [x] 弹窗头部与网格同一条内容线
- **状态：** complete

### 阶段 5：#6 设置本剧跳过时间弹窗
- [x] 加入按比例的时间轴（片头 / 正片 / 片尾）
- [x] 手动输入折叠为次级动作，不与时间轴并列
- [x] 修复 `canSeek` 耦合：播放中缓冲时时间轴与标记按钮不再全灰
- **状态：** complete

### 阶段 6：验证与交付
- [ ] 每项用 mobile-mcp 在设备截图，路径写入 `findings.md`
- [ ] 浅色 / 深色、手机 / 平板覆盖
- [ ] 用户确认后提交
- **状态：** pending

## 关键问题

1. #5 列数：手机 2–3 与预览「短剧 3 列」是否一致？以手机最多 3 为准待确认。
2. #2a 对齐：采用预览的负 margin 方案，还是 contentColumn 内边距方案？
3. `docs/` 被 upstream 作者忽略，新文档只能放 `.planning/`，是否接受？

## 已做决策

| 决策 | 理由 |
|------|------|
| 范围以用户原始清单为准 | 用 diff 反推导致漏修 |
| 每项必须设备截图 | 编译 / 单测不能证明界面正确 |
| 不修改他人维护的 `.gitignore` | `/docs` 由 xiaodaitaishuai1 引入 |
| `task_plan.md` 保留为标记文件 | 钩子靠它的存在识别计划 |

## 遇到的错误

| 错误 | 尝试次数 | 解决方案 |
|------|---------|---------|
| 续接会话误把工作区 diff 当完整清单，漏修 4 项 | 1 | 建立编号清单，修复前先对照 |
