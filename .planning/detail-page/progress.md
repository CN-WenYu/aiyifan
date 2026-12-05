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

## 2026-12-05 播放详情状态与选集

- Android 15 模拟器分别按 1080×2400 / 420 dpi 手机配置及 1600×2560 / 320 dpi 平板配置运行浅色和深色验收。
- 受控数据源首次请求保持挂起，确认骨架透明度变化，向上滑动后正文保持隐藏且滚动位置为 0。随后返回 I/O 失败，点击「重试」重新进入骨架，第二次请求成功后显示正文。
- 打开「全部选集」，手机有标题 2 列、只有序号 3 列，平板样本分别为 4 列和 5 列。有标题样本验证了换行及末尾完整呈现。
- 截图与临时验收用例位于 `artifacts/detail-page/states/`。用例通过 AndroidJUnitRunner 注入可控的详情响应，覆盖真实 Activity 布局与手势。在线片源服务和真机未纳入本轮验收。
- `:app:assembleDebug`、`:app:lintDebug` 与 `git diff --check` 通过。全量单测共 559 项，558 项通过。剩余 1 项是画中画锁定测试，Robolectric 在进入断言之前初始化字体时报 `FileSystemAlreadyExistsException`，用 Java 17 单独复查仍复现。

## 2026-12-05 选集标题与播放器跳过设置

- Android 15 模拟器在手机和平板尺寸下分别验证浅色、深色。截图位于 `artifacts/detail-page/skip-settings/`。
- 详情页隐藏两项设置入口。通过齿轮打开实际设置窗口，验证开关即时持久化，并打开本剧设置。
- 验证选集长标题显示两行且第二行省略。弹窗验证预填、标记、非法秒数拦截、保存及恢复默认草稿。
- 构建、Lint、相关单测 99 项和 diff 检查通过。原设备测试的空闲等待未返回，使用直接操作窗口控件的验收用例复测通过。全屏和真实片源未纳入这次复测。

## 2026-12-05 收藏与选集交互

- Android 15 模拟器按手机和平板尺寸验证浅色和深色。测试片包含 32 集可选数据。收藏前后比较图标像素与文字，验证填充态。
- 在轨道上注入左右滑动，验证两侧卡片分别居中及边界停止。选中后手动滑开，再触发播放器状态更新，轨道保持该位置。到列表首尾分别验证单侧渐变。
- 手机录屏逐帧检查选集弹窗的进入和退出。背景亮度在多帧变化，面板在同一位置改变透明度。
- 构建、Lint、相关单测 103 项与 `git diff --check` 通过。录屏、截图和临时验收用例位于 `artifacts/detail-page/rail-interactions/`。

## 2026-12-06 选集渐隐与时间轴

- Android 15 模拟器按手机和平板尺寸分别验证浅色与深色。选集轨两侧采样检查卡片像素从完全显示过渡到透明，确认详情列展示完整轨道宽度，首末集仍可抵达。
- 通过播放器齿轮进入本剧设置，验证进度条两端显示片头和片尾时长，标记和手动输入能立即更新标签。
- Debug 构建、Lint、40 项相关单测与 `git diff --check` 通过。截图和临时设备验收用例位于 `artifacts/detail-page/edge-fade-timeline/`。

## 2026-12-06 审查修复

- Android 15 模拟器在手机和平板尺寸、浅色和深色下通过验收。末集结束后点击卡片重新播放，挂起片源解析时横滑仍可用并阻止选集，解析完成后恢复点击。含 `4K` 的条目显示集号。
- Debug 构建、Lint 和 115 项相关单测通过。截图和验收用例位于 `artifacts/detail-page/review-fixes/`。
## 2026-12-06 审查修复复验（#23–#25）

- API 35 模拟器，手机 1080×2400 / 420 dpi、平板 1600×2560 / 320 dpi，两种主题均通过。受控番剧详情验证未绑定播放器时可点击齿轮、开启自动跳过并保存片头时间。本地测试视频验证全正片轨道及两端零值、手动滑出选中集再从弹窗选回居中、播放位置和暂停状态保留。
- 设备用例位于 `PlayerExperienceDeviceTest.kt`，分别为 `animeSkipSettingsCanBeSavedBeforeFirstPlayback`、`seriesSkipSettingsPersistAndWarningFollowsThePlayer` 和 `episodeRailCentersSelectionFromEitherSideAndPreservesUserScroll`。截图位于 `artifacts/detail-page/review-followup/`。
- `git diff --check`、`assembleDebug`、`assembleDebugAndroidTest` 和 `lintDebug` 通过。单测使用本地 SDK 依赖，Robolectric 的 API 35 与 API 28、34 分批运行均通过。混合运行时，画中画用例在 API 35 的 Robolectric 字体初始化阶段遇到 `FileSystemAlreadyExistsException`。
