# 悬浮舱（Dynamic Capsule）全应用 UI 重构清单

本清单追踪 Android 端（手机 + 平板 `w600dp`）与 HarmonyOS 端按 [设计基准](../design/dynamic-capsule-ui.md) 进行全量重构的条目与验收状态。

| 编号 | 用户原文或原意 | 当前状态 | 代码位置 | 验收证据 |
| --- | --- | --- | --- | --- |
| #1 | 统一浅/深色色板 Token、圆角阶梯、间距阶梯与骨架色板 | 已验收 | `app/src/main/res/values/colors.xml`, `values-night/colors.xml`, `dimens.xml`, `styles.xml` | Pixel 6 (API 35) 浅/深色实机截图验收 + `ThemeResourceContractTest` / `ThemeStyleContractTest` 通过 |
| #2 | Android 手机端底部悬浮导航舱 + 右侧独立搜索圆钮（亮/暗色独立材质隔离）与平板侧边 Rail | 已验收 | `activity_main.xml`, `layout-w600dp/activity_main.xml`, `MainActivity.kt` | Pixel 6 (API 35) 浅/深色实机截图验收（悬浮舱与搜索 FAB 隔离材质正确）；`w600dp` 平板 Rail 通过编译与 Lint（未连接平板设备） |
| #3 | Android 首页/短剧/番剧三页统一顶栏（标题+历史胶囊）与一级分类 Tabs + 右侧全部分类圆钮 | 已验收 | `fragment_home.xml`, `fragment_short_drama.xml`, `fragment_anime_explore.xml`, 对应 Fragment | Pixel 6 (API 35) 首页/短剧/追番实机截图验收 |
| #4 | Android 共享 3 列（平板 5 列）视频海报卡片（2:3 封面、右上评分、左下状态、片名+年份/类型） | 已验收 | `item_home_video.xml`, `VideoPosterCard.kt`, `HomeVideoAdapter.kt`, `VideoListAdapter.kt` | Pixel 6 (API 35) 首页/短剧/分类导航 3 列海报实机截图验收 + `ResponsiveGridContractTest` / `HomeLayoutContractTest` 通过 |
| #5 | Android 首页横向 3D 透视焦点轮播（居中放大、两侧斜切、背景氛围色与标题同步过渡）+ 继续观看横滑轨 | 已验收 | `HomeBannerAdapter.kt`, `HomeFragment.kt`, `item_home_banner.xml`, `item_continue_card.xml` | Pixel 6 (API 35) 浅/深色首页 3D 透视轮播与继续观看横滑轨实机截图验收 |
| #6 | Android 番剧探索页双快捷入口、热门轮播、继续观看一键播下一集与 7 天时间表长标题换行 | 已验收 | `AnimeExploreFragment.kt`, `AnimeExploreAdapters.kt`, `AnimeBrowseActivity.kt` | Pixel 6 (API 35) 追番探索页实机截图验收 |
| #7 | Android 下载首页精简为紧凑可点击「下载任务」入口卡 +「已下载影片」主角封面列表 | 已验收 | `DownloadLibraryFragment.kt`, `DownloadLibraryAdapters.kt`, `fragment_download_library.xml` | Pixel 6 (API 35) 下载页实机截图验收 + `DownloadLayoutContractTest` 通过 |
| #8 | Android「我的」页圆润剧照画框 + 2×2 功能宫格 + 胶囊设置行（含同时下载数/移动网络/主题） | 已验收 | `MineFragment.kt`, `fragment_mine.xml` | Pixel 6 (API 35) 浅/深色「我的」页实机截图验收 + `MineLayoutTest` 通过 |
| #9 | Android 播放详情页竖屏布局（去标题、左下白色小播放键、右下全屏、右上小窗+菜单、操作胶囊行、仅番剧源摘要卡、横向选集轨） | 已验收 | `VideoPlayerActivity.kt`, `activity_video_player.xml`, `AnimeSourceSummaryView.kt` | Pixel 6 (API 35) 播放详情页实机截图验收（复检确认四键「收藏/听视频/分享/下载」单行对齐、顶栏无重复听视频图标） |
| #10 | Android 播放详情页全屏横屏控件与右侧可滚动抽屉（右上听视频+菜单、右下选集/倍速/分辨率/退出全屏、含手动跳过入口） | 已修 | `VideoPlayerActivity.kt`, `PlayerSidePanel.kt`, `activity_video_player.xml` | 编译与 Lint 通过；横屏全屏侧抽屉未在真机横屏逐项截图 |
| #11 | Android 全量底部阻尼弹簧弹层与居中确认对话框（两态/三态锚点、10dp 选项卡、仅番剧数据源、非破坏性主钮品牌橙） | 已验收 | `AppBottomSheet.kt`, `AppBottomSheetDialog.kt`, `AppAlertDialog.kt`, `bottom_sheet_styles.xml`, `dialog_destructive_confirmation.xml` | Pixel 6 (API 35) 主题底部弹层实机截图验收 + 样式与 Lint 通过 |
| #12 | Android 全部分类筛选页改为页内多行可折叠横向 Tabs（收起 3 行 + 居中展开/收起）替代高级筛选弹窗 | 已验收 | `NavigationResultsActivity.kt`, `activity_navigation_results.xml` | Pixel 6 (API 35) 分类导航页 3 行折叠横向 Tabs + 居中「展开更多筛选」实机截图验收 |
| #13 | Android 全局搜索、下载任务详情、离线合集、观看历史、我的收藏、热门榜单、听视频封面化与浮岛风格重构 | 已验收 | `SearchActivity.kt`, `DownloadsActivity.kt`, `DownloadCollectionActivity.kt`, `ListenVideoActivity.kt` 及对应布局 | Pixel 6 (API 35) 搜索页实机截图验收 + 其余二级页编译与 Lint 通过 |
| #14 | Android 全站水平/垂直边缘渐隐、横向 Tabs 选中自动居中、视频列表交错弹性入场、1:1 网络骨架屏 | 已验收 | `HorizontalEdgeFade.kt`, `VerticalEdgeFade.kt`, `StaggeredEntrance.kt`, `SkeletonLayout.kt`, `PosterGridView.kt` | Pixel 6 (API 35) 水平 Tab 边缘渐隐与根页 104dp 悬浮舱底部渐隐实机复检通过 |
| #15 | Android 平板（`w600dp`）全量适配（侧边 Rail、5 列海报、2 列列表、双栏播放详情、居中弹层） | 已修 | `values-w600dp/dimens.xml`, `layout-w600dp/activity_main.xml` | 编译、UI 契约单测与 Lint 通过；当前仅连接 Pixel 6 手机，未在物理平板上截图 |
| #16 | HarmonyOS 端色板/圆角/间距 Token、底部悬浮导航舱、首页/短剧/番剧/下载/我的与播放详情及弹窗对齐悬浮舱风格 | 已修 | `HarmonyOS/entry/src/main/resources/base/element/color.json`, `dark/element/color.json`, `CapsuleTheme.ts`, `CapsuleDock.ets`, `MainPage.ets`, `VideoPage.ets` 等 | `node --test "HarmonyOS/tests/*.test.cjs"` 5/5 通过；本机未安装 DevEco Studio / `hvigorw`，未执行 HAP 构建与真机运行 |
| #17 | 优化 Android 下载页「下载任务」入口卡：多任务并发下载时将「剧集文案 + 单集百分比 + 专属 3dp 进度条」作为整槽上下翻滚轮播，右上展示轮播页码与队列总项数，并在活跃下载与失败并存时露出失败计数副角标（扩展 #7 入口卡状态与动效）。 | 已验收 | `fragment_download_library.xml`, `view_download_queue_slot.xml`, `bg_queue_badge_failed.xml`, `DownloadQueueEntryPresentation.kt`, `DownloadQueueEntryController.kt`, `DownloadLibraryFragment.kt` | `PocketTools` (API 35) 浅/深色轮播、活跃+失败混合态、纯失败态、未知长度暂停空态及 `360dp + 1.35×` 窄屏大字号截图 `artifacts/download-queue-ticker/phone/`；`TabletTest` (`w600dp`, API 35) 浅/深色轮播截图 `artifacts/download-queue-ticker/tablet/`；`DownloadQueueEntryPresentationTest` / `DownloadLayoutContractTest` 通过 |
