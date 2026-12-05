# 播放详情验收记录

[需求编号与原证据路径](../requirements/player-detail.md) · [设计基准](../design/player-detail.md)

以下汇总 2026-12-05 至 12-06 的验收。设备产物路径指向执行验收时的本地工作区。复验使用仓库中的 [PlayerExperienceDeviceTest](../../app/src/androidTest/java/com/aiyifan/app/feature/video/PlayerExperienceDeviceTest.kt) 和项目的[设备测试流程](../android-development.md#构建与验证)。

## 2026-12-05 初版修复

| 测试 | 结果 |
|------|------|
| EpisodeCardWidthPolicyTest | 9/9 通过 ✅ |
| EpisodePickerLayoutTest | 12/12 通过 ✅ |
| :app:compileDebugKotlin | 通过 ✅ |
| :app:assembleDebug | 通过 ✅（13M） |

### 设备验证（`emulator-5554`，PocketTools，1080x2400）

| 编号 | 验证项 | 结果 | 截图 |
|------|--------|------|------|
| #2a | 轨道左端：首卡片左缘与标题同一条线 | ✅ 通过 | `artifacts/detail-page/verify/06-left-edge-zoom.png` |
| #2b | 轨道右端：卡片淡出到 page_bg，非硬裁切 | ✅ 通过 | `artifacts/detail-page/verify/05-right-edge-zoom.png` |
| #3 / 居中 | 切到第 2 集后当前集滚到视口正中 | ✅ 通过 | `artifacts/detail-page/verify/07-skip-sheet.png` |
| #4 | 「自动跳过片头片尾」副标题有真实数值 | ✅ 显示「片头 00:00」 | `artifacts/detail-page/verify/04-detail-scrolled.png` |
| #5 | 手机 3 列 / 平板 5 列 | ✅ 两侧均通过 | `artifacts/detail-page/verify/11-picker-phone.png`、`artifacts/detail-page/verify/23-tablet-picker.png` |
| #6 | 播放中时间轴三段 | ✅ 通过（修复后） | `artifacts/detail-page/verify/29-tablet-timeline-fixed.png`、`artifacts/detail-page/verify/32-timeline-zoom.png` |

`SeriesSkipMarkers` 的 5 项单测通过。#6 核对了同一集、有效时长和进度、无播放错误等标记条件。平板播放中打开本剧设置时，时间轴和标记按钮可用。后续以 #12、#13 的入口和布局为准。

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

## 复验最近三项

启动 API 35 手机或平板模拟器，然后在仓库根目录运行以下命令。分别在浅色和深色重复设备检查。

```sh
rtk proxy bash gradlew :app:connectedDebugAndroidTest \
  '-Pandroid.testInstrumentationRunnerArguments.class=com.aiyifan.app.feature.video.PlayerExperienceDeviceTest#animeSkipSettingsCanBeSavedBeforeFirstPlayback,com.aiyifan.app.feature.video.PlayerExperienceDeviceTest#seriesSkipSettingsPersistAndWarningFollowsThePlayer,com.aiyifan.app.feature.video.PlayerExperienceDeviceTest#episodeRailCentersSelectionFromEitherSideAndPreservesUserScroll'
```

核对首次播放前可保存跳过设置、零跳过时仍显示时间轴及左右标签、从弹窗重选当前集时回到视口中央。按[界面工作流](../../conventions/ui-workflow.md)保留截图。
