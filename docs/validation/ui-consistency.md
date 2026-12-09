# 弹窗与操作栏验收

[编号清单](../requirements/ui-consistency.md) · [弹窗容器](../design/components/dialogs.md) · [操作栏与分组](../design/patterns/action-bars.md)

## Android 首页圆形图标（#5）

- 2026-12-09 使用 `Aiyifan_PiP_API37` 模拟器从应用启动入口进入首页。在 1080×2400 / 420 dpi 手机窗口和 1600×2560 / 320 dpi 平板窗口下各核对浅色与深色。四组截图均显示 44dp 的白底圆形图标，四角露出页面背景。
- 截图位于本地 `artifacts/ui-consistency/home-round-icon/`，文件名为 `phone-light.png`、`phone-dark.png`、`tablet-light.png` 和 `tablet-dark.png`。复验时在「我的 → 主题」切换主题，再返回首页查看左上角。
- Debug APK 构建、33 项首页单测和 Android Lint 通过。

## Android 操作按钮圆角（#4）

- 在 Android Studio `salt_x86`（API 36）核对 1080×2340 手机和 1600×2560 平板窗口。两种窗口均查看浅色与深色，另以 1.5 倍字号核对布局。详情页三个按钮完整显示 24dp 圆角，收藏和分享无描边，下载为橙色。截图位于 `artifacts/detail-page/rounded-actions-and-replay/`。
- 登录、搜索、本地媒体、下载和确认弹窗的有背景操作迁移到共享按钮样式。构建和 Android Lint 通过。模拟器截图覆盖影片详情、片源面板及其操作，其他页面通过资源检查。

## 排查范围

| 范围 | 发现与处理 |
| --- | --- |
| Android 底部弹层 | 核对选集、下载选集和联网授权、删除确认、播放器设置与定时、片源、主题和同时下载数量。选集及下载弹窗在显示后调用页面级系统栏绘制，导航栏区域被页面背景覆盖。统一由弹层绘制背景并处理内容避让。 |
| Android 居中弹窗 | 追番更新确认和更新提示直接创建 AppCompat 对话框，统一使用项目 Material 主题。 |
| Android 一级页面 | 核对首页、短剧、追番、下载和我的，以及宽屏导航栏。首页搜索入口增至 48dp，搜索与历史之间留 8dp。下载编辑的尾侧文字按正文对齐。 |
| Android 二级页面 | 核对分类、热门、搜索、追番列表、收藏、历史、登录、本地媒体，以及下载合集和下载任务。下载两页复用编辑动作样式与底部选择栏。 |
| Android 播放与图片工具 | 核对竖屏与全屏播放器、本地播放器、图片预览及小窗。相邻菜单和图片按钮补足热区间隙，本地倍速及详情操作组使用 48dp 热区。播放器窄屏横滑和小窗手势沿用各自的页面规格。 |
| HarmonyOS | 核对首页、热门、我的和详情。收紧收藏、历史和剧集各自的列表间距，加大组间距，统一顶部和底部操作的尺寸。本地缺少 DevEco/HarmonyOS SDK，构建和设备验证待补。 |

## 复验步骤

1. 播放详情打开「选集」，检查面板和导航栏区域颜色一致，手势条清晰，选择项高于系统栏。返回或点击外部应关闭。横屏切换到播放器侧面抽屉。
2. 下载选择中选两集，再全选和取消全选。滚动到最后一集时主动作仍可点。下载合集进入编辑，选择两集后打开「删除」。检查底边颜色，取消后选择保留，确认后列表和缓存记录更新。
3. 在主题选择、定时暂停及下载数量中切换选项，检查当前选择和关闭行为。播放中打开追番更新确认，检查居中位置、浅深色和取消按钮。
4. 从下载库进入合集和任务，检查「编辑／完成」文字与 16dp 正文边缘对齐。两种状态下点文字周围的内边距也应触发动作。检查底部「全选」和「删除」热区有间隔。
5. 手机与平板各切换浅色、深色复验。同一设备切换字体放大和系统导航方式时，复查文字、触控和安全区。

## 2026-12-07 验证

- 静态检查通过 `git diff --check` 和 Google DESIGN.md CLI 0.4.0。设计规范以已入库规格和 Android 实测为依据。
- Debug 应用包、设备测试包及 Android Lint 通过 `:app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`。
- 本地通过 130 项共享界面、首页和下载测试。全量 558 项测试在本地 SDK 缓存下有一项既有的 Robolectric 字体资源冲突。该类用 API 28 和 34 独立复跑通过。
- 设备为 API 35 模拟器，手机 1080×2400 / 420 dpi，平板 1600×2560 / 320 dpi。两种设备形态各通过浅色和深色的 5 项复验，包括播放选集和全屏抽屉、下载库到合集及任务页、下载选择、追番更新确认和主题弹层。
- 四组截图逐一采样选集、下载选择和删除确认底边中心，12 个样本均与相应主题的 `surface` 相同。手机浅色在三键导航和 1.3 倍字体下补跑选集和下载管理两项，通过。
- 最终截图与设备日志放在本地 `artifacts/ui-consistency/{phone-light,phone-dark,tablet-light,tablet-dark}/`。弹窗证据为 `playback-episodes-bottom-sheet.png`、`download-sheet-selected.png`、`download-collection-confirm.png` 和 `anime-update-confirmation.png`。工具栏证据为 `download-library-toolbar.png`、`download-collection-list.png`、`download-collection-edit.png`、`download-queue-toolbar.png` 和 `download-queue-edit.png`。三键导航结果放在 `phone-three-button-font-1.3/`。
- Android 旧版导航样式、弹层下拖、居中更新进度、图片预览与本地播放器各主题的逐项视觉验收待补。HarmonyOS 当前只有源码检查。
