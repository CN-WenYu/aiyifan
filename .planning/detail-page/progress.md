# 进度日志（滚动，最多保留 20 行）

> 钩子只显示本文件最后 20 行，请把最新的写在最下面，旧条目及时删除。

## 2026-12-05

- 排查「为什么反复漏修」：续接会话上下文为空 + 旧会话记录已丢失 + 用 diff 反推范围
- 初始化 `.planning/detail-page/`，恢复 6 条编号清单
- 查明 `/docs` 由 upstream 作者引入，决定不修改
- 新建 `design-baseline.md`；确认列数：手机 3 / 平板 5 / 番剧 4
- 规则并入 `AGENTS.md` 与 `conventions/ui-workflow.md`
- 精简台账：三文件合计约 163 行；`task_plan.md` 保留为钩子标记文件
- 阶段 2：#2a 轨道负 16dp margin 贴两沿 + #2b 两端渐隐 `bg_episode_rail_fade_start/end`
- 阶段 3：#4 跳过区副标题改为真实数值（`SeriesSkipLabels.summary`），保存后即时回写
- 阶段 4：#5 无标题列数按设备：手机 3 / 平板 5；`columnsFor` 增加 `maxColumns` 参数
- 阶段 5：#6 跳过时间弹窗加时间轴（三段 weight + 空态），`SeriesSkipLabels.track` 按比例算
- 中途出错并修正 3 次：`SeriesSkipLabels` 缺 `R` 导入；`renderTimeline` 误写进 Activity（应属 Sheet）；空编辑拼坏 `bindTime` 行尾

## 测试结果

| 测试 | 结果 |
|------|------|
| EpisodeCardWidthPolicyTest | 9/9 通过 ✅ |
| EpisodePickerLayoutTest | 12/12 通过 ✅ |
| :app:compileDebugKotlin | 通过 ✅ |
| :app:assembleDebug | 通过 ✅（13M） |
| 设备视觉验证 | 进行中 ⏳ 手机 AVD `PocketTools` |

## 设备验证记录（`emulator-5554`，PocketTools，1080x2400）

| 编号 | 验证项 | 结果 | 截图 |
|------|--------|------|------|
| #2a | 轨道左端：首卡片左缘与标题同一条线 | ✅ 通过 | `artifacts/detail-page/verify/06-left-edge-zoom.png` |
| #2b | 轨道右端：卡片淡出到 page_bg，非硬裁切 | ✅ 通过 | `artifacts/detail-page/verify/05-right-edge-zoom.png` |
| #3 / 居中 | 切到第 2 集后当前集滚到视口正中 | ✅ 通过 | `artifacts/detail-page/verify/07-skip-sheet.png` |
| #4 | 「自动跳过片头片尾」副标题有真实数值 | ✅ 显示「片头 00:00」 | `artifacts/detail-page/verify/04-detail-scrolled.png` |
| #5 | 手机 3 列 / 平板 5 列 | ✅ 两侧均通过 | `11-picker-phone.png`、`23-tablet-picker.png` |
| #6 | 播放中时间轴三段 | ✅ 通过（修复后） | `29-tablet-timeline-fixed.png`、`32-timeline-zoom.png` |

### #6 真实根因与修复（此前我误判两次）

- **误判 1**：以为是「只在 `show()` 末尾画一次」，还擅自把判定改成看 `times`。已回退。
- **误判 2**：以为空态是基准行为；但截图中进度条已是 08:27 / 11:03，时长与位置都有效，
  空态不可能是基准。
- **真根因**：`showSeriesSkipSheet()` 用 `playbackController.canSeek` 决定要不要读 markers。
  `canSeek` 为进度条拖拽设计（`isPrepared && !isLoading && engine.isReady && durationMs > 0`），
  播放中短暂缓冲时它是 false，于是 markers 恒为空，时间轴和「标为…」按钮全灰。
- **修复**：抽出 `SeriesSkipMarkers.canMark(sameEpisode, hasPlaybackError, positionMs, durationMs)`，
  只依赖「同一集 + 无错误 + 有真实时长与进度」，不再耦合 `isLoading` / `isReady`。
- **验证**：`SeriesSkipMarkersTest` 5/5 通过（新增「加载中仍可标记」与「无有效位置不可标记」两条）；
  平板播放中打开设置，三段标签与两个「标为…」按钮均正常。

## 错误日志

| 日期 | 错误 | 解决 |
|------|------|------|
| 2026-12-05 | 续接会话误把工作区 diff 当完整清单，漏修 4 项 | 建立编号清单，修复前先对照 |
| 2026-12-05 | #6 时间轴只在 `show()` 末尾画一次，输入框初始为 0 → 永远空态 | 并入 `renderSummaries()`，随输入重画 |
| 2026-12-05 | #6 真根因：`canSeek` 混入 `!isLoading`/`engine.isReady`，播放中缓冲时 markers 恒空 | 抽出 `SeriesSkipMarkers.canMark`，只依赖时长与进度；5/5 测试通过 |
| 2026-12-05 | 本轮曾把 `SeriesSkipLabels` 漏 `R` 导入、把 `renderTimeline` 写进 Activity | 按弹窗归属移回 `SeriesAutoSkipSheet` |
| 2026-12-05 | 无边框按钮按热区边缘对齐，图标比正文多缩进 16dp | 规则写入 `conventions/ui-workflow.md` 第六节 + `AGENTS.md` 一行指针 |
