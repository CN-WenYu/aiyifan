# Android 加载骨架

当前覆盖播放详情、短剧、首页、搜索结果和追番。通用规则见[加载骨架设计](../design/patterns/loading-skeleton.md)，验证步骤和结果见[验收记录](../validation/loading-skeleton.md)。

| 编号 | 用户原文或原意 | 当前状态 | 代码位置 | 验收证据 |
| --- | --- | --- | --- | --- |
| #1 | 以视频播放详情为基准，统一 Android 骨架的样式、动效和启停行为，并写入项目规则 | 已验收 | `core/ui/SkeletonLayout.kt`、`view_video_detail_skeleton.xml` | `artifacts/loading-skeleton/verified/phone/light-on/player-detail-loading.png`、`artifacts/loading-skeleton/verified/tablet/dark-off/player-detail-loading-static.png` |
| #2 | 短剧首次加载、切换到未就绪的分类和无内容时重试，使用与正文网格对齐并填满首屏的骨架 | 已验收 | `ShortDramaFragment.render`、`PosterGridView.onMeasure` | `artifacts/loading-skeleton/viewport-fix/emulator-5554-native-dark/short-drama-loading.png`、`artifacts/loading-skeleton/viewport-fix/emulator-5556-native-light/short-drama-loading.png`、`artifacts/loading-skeleton/viewport-fix/emulator-5556-230-light/short-drama-loading-static.png` |
| #3 | 短剧已有内容时，下拉刷新保留原列表，分页在列表底部反馈 | 已验收 | `ShortDramaFragment.render` | `artifacts/loading-skeleton/verified/phone/light-on/short-drama-refresh.png`、`artifacts/loading-skeleton/verified/phone/light-on/short-drama-pagination.png` |
| #4 | 短剧顶部分类等待加载时整条分类栏显示同款骨架，请求结束后再显示「全部」和对应分类。已加载的短剧内容继续可用 | 已验收 | `ShortDramaFragment.loadCategories`、`fragment_short_drama.xml` | `artifacts/loading-skeleton/category-strip-verified/overview.png`、`artifacts/loading-skeleton/category-strip-verified/tablet/dark-off/short-drama-category-strip-loading-static.png` |
| #5 | 首页首次加载显示分类栏、横幅和海报网格骨架。切换分类时保留标签及继续观看，已有内容的下拉刷新和分页保留原列表 | 已验收 | `HomeFragment`、`HomeStatusAdapter`、`HomeBannerAdapter` | `artifacts/loading-skeleton/home-search/phone/light-on/home-loading.png`、`artifacts/loading-skeleton/home-search/tablet/dark-on/home-category-switch.png` |
| #6 | 提交搜索后在结果区显示同款骨架，输入联想和历史仍按原流程展示 | 已验收 | `SearchActivity.renderSearchState`、`activity_search.xml` | `artifacts/loading-skeleton/home-search/phone/light-on/search-loading.png`、`artifacts/loading-skeleton/home-search/tablet/dark-off/search-loading-static.png` |
| #7 | 短剧内容区显示骨架期间，下拉手势不取消或重启当前请求 | 已验收 | `ShortDramaFragment.render` | `artifacts/loading-skeleton/review-fixes/tablet/dark-on/short-drama-after-pull-during-load.png`、`artifacts/loading-skeleton/review-fixes/phone/light-off/short-drama-refresh.png` |
| #8 | 窄屏搜索骨架的文字占位适应文本列宽度，保留圆角 | 已验收 | `item_search_result_skeleton.xml` | `artifacts/loading-skeleton/review-fixes/phone/narrow-light-off/search-loading-static.png` |
| #9 | 追番页热门番剧和推荐在首载及无内容时重试显示骨架，分别随请求结束切换 | 已验收 | `AnimeExploreFragment`、`AnimeExploreHeaderAdapter` | `artifacts/tab-performance/phone/anime-light-1.png`、`artifacts/tab-performance/tablet/anime-dark-0.png` |
| #10 | 首页首载和切换分类显示正文骨架期间，连续下拉不取消或重启当前请求。请求结束后恢复下拉刷新 | 已验收 | `HomeFragment.renderFeedStatus` | `artifacts/loading-skeleton/home-refresh-regression/overview.png` |
