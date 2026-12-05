# 发现与决策

> 本文件是详情的**唯一需求来源**。开工前先读这里，按编号逐条核对，不得用 diff 或 review 报告反推范围。
> 只有「验收证据」列有设备截图路径时，状态才能写 `已验收`。

## 用户原始问题（来源：旧会话 `2ff401ac` 摘要，2026-12-04；用户 2026-12-05 确认「都没有被修复」）

| 编号 | 用户原话/原意 | 状态 | 代码位置 | 验收证据 |
|------|--------------|------|---------|---------|
| #1 | 下载按钮颜色和预览不一致 | 已验收 | `activity_video_player.xml:147`、`styles.xml` `EpisodeActionButton.Primary` | `09-after-fix.png` |
| #2a | 选集的选项和片源没有和页面其它组件对齐 | 已验收 | 外层 FrameLayout 负 16dp margin（`episode_rail_negative_margin`） | `06-left-edge-zoom.png` |
| #2b | 左右两侧滚动的区域应该渐隐消失，而不是直接消失 | 已验收 | `bg_episode_rail_fade_start` 16dp / `bg_episode_rail_fade_end` 22dp | `05-right-edge-zoom.png` |
| #3 | 选集在详情页底部的宽度太宽 | 已验收 | `BoundedWidthLinearLayout`、`episode_card_max_width` | `04-detail-scrolled.png` |
| #4 | 自动跳过片头片尾和设置跳过时间还是和预览不一致 | 已验收 | `SeriesSkipLabels.summary` 真实数值；单集隐藏 | `04-detail-scrolled.png`、`19-tablet-detail.png` |
| #5 | 弹窗不要固定三列，按内容动态，最少两列最多 3 列，内容垂直水平居中 | 已验收 | 手机 3 列 / 平板 5 列 | `11-picker-phone.png`、`23-tablet-picker.png` |
| #6 | 设置跳过时间的弹窗还是和预览不一致 | 已验收 | 时间轴 + `SeriesSkipMarkers.canMark` 解耦 | `29-tablet-timeline-fixed.png`、`32-timeline-zoom.png` |

用户补充要求：**「所有的 UI 样式都应该参考预览，如果没有则创建！我们以后的样式也会以这个页面为基准！」**

## 用户澄清

### 2026-12-06 审查修复补充

| 编号 | 用户确认的修复范围 | 状态 | 代码位置 | 验收证据 |
|---|---|---|---|---|
| #23 | 首次播放番剧前可从齿轮打开并保存跳过设置 | 已验收 | `PlayerSettingsSheet.kt:33`、`VideoPlayerActivity.kt:477` | `artifacts/detail-page/review-followup/phone/review-anime-settings-before-play.png` |
| #24 | 已知时长且跳过时间为零时，保留时间轴和左右时间文本 | 已验收 | `SeriesSkipLabels.kt:17` | `artifacts/detail-page/review-followup/phone-dark/review-zero-skip-timeline.png` |
| #25 | 从选集弹窗重选当前集时，选集轨回到该集 | 已验收 | `VideoPlayerActivity.kt:399`、`VideoPlayerActivity.kt:1246` | `artifacts/detail-page/review-followup/tablet/review-picker-recentered.png` |

### 2026-12-06 审查修复

| 编号 | 用户确认的修复范围 | 状态 | 代码位置 | 验收证据 |
|---|---|---|---|---|
| #20 | 播完后点击当前集可重播 | 已验收 | `VideoPlayerActivity.kt:381`、`VideoPlaybackController.kt:515` | `artifacts/detail-page/review-fixes/phone/replay-dark.png` |
| #21 | 片源解析期间明确暂停选集动作，轨道仍能横滑 | 已验收 | `SimpleAdapters.kt:34`、`VideoPlayerActivity.kt:1212` | `artifacts/detail-page/review-fixes/phone/loading-light.png` |
| #22 | `4K` 等画质标签不进入剧集标题和集号 | 已验收 | `EpisodeTitles.kt:24` | `artifacts/detail-page/review-fixes/tablet/quality-light.png` |

### 2026-12-06 选集渐隐与时间轴

| 编号 | 用户原话或原意 | 状态 | 代码位置 | 验收证据 |
|---|---|---|---|---|
| #18 | 补充之前提到的选集边缘渐隐 | 已验收 | `EpisodeRailView.kt:15` | `artifacts/detail-page/edge-fade-timeline/phone/fade-close-up.png` |
| #19 | 设置本剧跳过时间弹窗的进度组件左右两侧仍需显示时间文本 | 已验收 | `SeriesAutoSkipSheet.kt:49` | `artifacts/detail-page/edge-fade-timeline/phone/skip-light.png`、`artifacts/detail-page/edge-fade-timeline/tablet/skip-dark.png` |

#18 重新打开 #17。旧遮罩会变暗，且详情列默认裁剪内边距，最外侧的渐变被截断。

### 2026-12-05 本轮收藏与选集交互

| 编号 | 用户原话或原意 | 状态 | 代码位置 | 验收证据 |
|---|---|---|---|---|
| #14 | 已收藏使用填充图标 | 已验收 | `VideoPlayerActivity.kt:552` | `artifacts/detail-page/rail-interactions/phone/favorite-light.png` |
| #15 | 选集弹窗全屏遮罩淡入淡出，避免从底部推上去 | 已验收 | `EpisodePickerSheet.kt:41`、`bottom_sheet_styles.xml:7` | `artifacts/detail-page/rail-interactions/phone/preview.mp4` |
| #16 | 底部选集可左右滑动，停止闪烁，点击左右两侧的选项平滑居中，边界处自然停止 | 已验收 | `VideoPlayerActivity.kt:377` | `artifacts/detail-page/rail-interactions/phone/preview.mp4`、`artifacts/detail-page/rail-interactions/tablet/centered-dark.png` |
| #17 | 选集两侧从透明渐变到半透明黑色，呈现逐渐消失的效果 | 部分（由 #18 重新验收） | `activity_video_player.xml` | 上一轮截图留档 |

#16 和 #17 重新验收旧版的居中和边缘渐隐。

### 2026-12-05 本轮选集和播放器设置

| 编号 | 用户原话或原意 | 状态 | 代码位置 | 验收证据 |
|---|---|---|---|---|
| #11 | 选集的选项标题最多显示两行 | 已验收 | `item_episode_pick.xml:37` | `artifacts/detail-page/skip-settings/phone/picker-dark.png` |
| #12 | 自动跳过片头片尾和设置本剧跳过时间放到视频右下角的设置弹出菜单 | 已验收 | `VideoPlayerActivity.kt:172`、`PlayerSettingsSheet.kt:49` | `artifacts/detail-page/skip-settings/phone/detail-light.png`、`artifacts/detail-page/skip-settings/phone/gear-dark.png` |
| #13 | 优化设置本剧跳过时间的弹窗，去掉重复内容，理顺布局和交互 | 已验收 | `sheet_series_auto_skip.xml:2`、`SeriesAutoSkipSheet.kt:21` | `artifacts/detail-page/skip-settings/phone/skip-light.png`、`artifacts/detail-page/skip-settings/tablet/skip-dark.png` |

#11 补充 #10 的标题规则。本轮入口与弹窗以 #12、#13 为准，旧 #4、#6 的截图作为历史记录。

### 2026-12-05 本轮播放详情需求

| 编号 | 用户原话或原意 | 状态 | 代码位置 | 验收证据 |
|---|---|---|---|---|
| #7 | 刚进入时骨架动画没有正常显示，样式和实际内容不相符 | 已验收 | `view_video_detail_skeleton.xml:2`、`VideoDetailSkeletonView.kt:11` | `artifacts/detail-page/states/phone/loading-light.png`、`artifacts/detail-page/states/tablet/loading-dark.png` |
| #8 | 骨架要和内容切换，加载中不能向下滑到其它标题和组件 | 已验收 | `activity_video_player.xml:58`、`VideoPlayerActivity.kt:609` | `artifacts/detail-page/states/phone/loading-after-swipe-light.png`、`artifacts/detail-page/states/tablet/content-dark.png` |
| #9 | 增加独立的详情加载失败状态 | 已验收 | `VideoPlayerActivity.kt:437` | `artifacts/detail-page/states/phone/failure-dark.png`、`artifacts/detail-page/states/tablet/failure-light.png` |
| #10 | 手机番剧选集两列，电视剧和短剧只有序号时按三列考虑，未来可能有标题 | 已验收 | `EpisodePickerSheet.kt:198`、`item_episode_pick.xml` | `artifacts/detail-page/states/phone/picker-titled-dark.png`、`artifacts/detail-page/states/phone/picker-numbered-light.png`、`artifacts/detail-page/states/tablet/picker-numbered-light.png` |

- 手机一屏约放下 2.5 个剧集；弹窗内容居中
- 弹窗列数：手机最多 3、平板最多 5、番剧 2–4
- 「问题都需要修复」，不允许只修一部分

## 研究发现

- 设计基准 `.impeccable/preview/episode-rail-and-skip.html` 被 `.gitignore` 排除，换机器即丢失；因此规格已抄进 `design-baseline.md`。
- `docs/` 由 upstream 作者 `xiaodaitaishuai1` 在 `4b0a719`（2026-08-03）加入忽略，按决定不修改。
- `docs/app-replica-v1/08-episode-detail-visual-spec.md` 不含选集轨、跳过区、时间轴规格。
- 旧会话曾两轮报告同一批问题（4 条 → 6 条，其中 4 条重复），中间有一次「已修复」汇报。
- 旧会话记录 `7ae707ee` 在磁盘上已不存在，续接会话只收到一句话，没有任何清单。

## 预览规格摘录（完整版见 `design-baseline.md`）

- 轨道：`margin-inline: -16px; padding: 1px 16px 3px`，贴到内容列两沿，首卡片与标题对齐。
- 渐隐：`mask-image: linear-gradient(90deg, transparent 0, #000 16px, #000 calc(100% - 22px), transparent 100%)`。
- 卡片：高 60px、padding 0 12px、圆角 10px、间距 8px、min 78px、max 手机 148px。
- 跳过区行：grid 两列、gap 12px、min-height 56px、padding 10px 2px、底部细分隔线。
- 跳过区第二行：`片头 01:30 · 片尾 01:30`（真实数值）。
- 跳过时间弹窗：含按比例画的时间轴（片头 / 正片 / 片尾）。
- 弹窗网格：gap 8px、padding 4px 0 8px、列宽有上限。

## 技术决策

| 决策 | 理由 |
|------|------|
| 范围以本文件编号清单为唯一来源 | 用 diff 反推导致上轮漏修 |
| 每项必须有设备截图才勾选 | 编译 / 单测不能证明界面正确 |
| 保留 `task_plan.md` 作标记文件，不删 | 钩子靠它的存在识别计划 |
| 不改他人维护的 `.gitignore` | `/docs` 非我们引入 |

## 遇到的问题

| 问题 | 解决方案 |
|------|---------|
| 旧会话记录已删除，原始清单不可恢复 | 从旧会话摘要恢复，并请用户确认补全 |
| 台账过长导致钩子注入被截断 | 压缩为三文件、总量控制在 ~90 行 |
