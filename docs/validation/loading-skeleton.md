# Android 加载骨架验收

关联[编号清单](../requirements/loading-skeleton.md)和[设计规则](../design/patterns/loading-skeleton.md)。

1. 在手机和平板打开播放详情，用受控请求停在加载中，检查明暗配色、透明度变化、骨架与正文的独立性。返回失败后重试，再返回正文。关闭系统动画后重复加载，检查透明度保持为 1.0。
2. 在手机和平板打开短剧，记录首载与正文的对应截图。比较第一行边界、每行列数、海报比例和间距。确认首屏最后一行的各列都有占位，包括只露出部分高度的行。切换未加载的分类，确认只替换内容区。分别返回成功、空结果和失败，检查终态并从失败重试。
3. 有数据时下拉刷新，再触发下一页。挂起请求，确认原有卡片保留，分别由下拉指示和列表尾部提示表达等待。

## 自动化复验

构建和安装 Debug APK 与测试 APK，运行 [LoadingSkeletonDeviceTest](../../app/src/androidTest/java/com/aiyifan/app/core/ui/LoadingSkeletonDeviceTest.kt)。用例注入挂起、失败、恢复、空结果、刷新和分页响应，并逐列比对短剧首行占位与真实海报的屏幕坐标。

```sh
bash gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb shell am instrument -w -e class com.aiyifan.app.core.ui.LoadingSkeletonDeviceTest \
  -e skeletonTheme light -e skeletonAnimations on \
  com.aiyifan.app.test/androidx.test.runner.AndroidJUnitRunner
```

用 `skeletonTheme` 指定 `light` 或 `dark`。设备全局设置 `animator_duration_scale` 为 `1` 时传 `skeletonAnimations on`，为 `0` 时传 `off`，复验后还原设备设置。用例截图写到应用的 `files/loading-skeleton/` 目录，可通过 `adb exec-out run-as com.aiyifan.app cat files/loading-skeleton/<截图文件名>` 导出。

## 2026-12-06 首批验收

- 构建通过。执行了 `:app:assembleDebug` 和 `:app:assembleDebugAndroidTest`。
- Android Lint 和静态 diff 检查通过。执行了 `:app:lintDebug` 和 `git diff --check`。
- 35 项相关本地单测通过，覆盖短剧、播放详情布局和响应式网格。
- Android 15（API 35）手机 1080×2400 / 420 dpi 与平板 1600×2560 / 320 dpi，分别验收浅色、深色、开启动画和关闭动画。两条设备用例共执行 16 次并通过。受控数据覆盖短剧首载、失败重试、分类空结果、保留列表刷新与分页，以及详情从骨架到错误、重试和正文。
- 平板初测发现骨架首帧仍以两列排版。将列数计算提前到测量阶段后，手机两列和平板四列的首排海报与骨架逐列比对通过。截图和测试输出见 `artifacts/loading-skeleton/verified/`。本轮设备证据来自模拟器与受控数据。
- 截图复验发现底部状态会被可折叠标题栏的滚动区域裁剪。状态栏移到滚动区域外后，设备用例确认空态、分页提示和重试入口完整可见，并用点击坐标触发重试。

## 2026-12-06 首屏占位复验（#2）

- 在 Android 15 平板模拟器上将 1600×2560 的显示密度设为 230 dpi，复现五列骨架首屏缺块。新增断言按实际卡片高度检查首屏末行，修复前报缺少第 30 个占位，修复后通过。
- Android 15 手机 1080×2400 / 420 dpi，以及平板 1600×2560 / 320、230、200 dpi 共通过 6 次短剧设备用例，覆盖两列、四列、五列，以及浅色、深色和静态占位。截图和测试输出见 `artifacts/loading-skeleton/viewport-fix/`。
- Debug 应用与测试包构建、Android Lint、23 项短剧及响应式网格单测和 `git diff --check` 通过。

## 2026-12-06 短剧分类栏（#4）

- 延迟分类请求并先返回短剧列表。等待期间分类栏仅显示骨架，列表可以继续浏览。分类请求成功后，「全部」及返回的分类同时显示，分类栏高度保持一致。空结果和失败时结束骨架并显示「全部」。
- Android 15 手机和平板模拟器分别验证浅色、深色和关闭动画，共通过 12 次短剧用例。两个设备上的横向滚动回归均通过。截图与日志见 `artifacts/loading-skeleton/category-strip-verified/`。
- Debug 应用与测试包构建、Android Lint、23 项相关单测和 `git diff --check` 通过。

## 2026-12-06 首页与搜索（#5、#6）

- 先挂起首页分类，再分别返回标签和视频。核对分类骨架先结束，横幅和网格骨架随后切换，首排海报与正文坐标相同。验证有内容时下拉刷新、切换分类及分类空结果。
- 搜索从历史进入联想后提交查询，确认提交后才出现骨架。验证请求失败、点击重试、成功展示、再次提交和清空输入恢复历史。
- Android 15 手机和平板分别运行浅色、深色、关闭动画组合。首页、搜索和短剧用例共通过 18 次，横向滚动用例另通过两次。截图与日志见 `artifacts/loading-skeleton/home-search/`。
- Debug 应用与测试包构建、Android Lint、84 项相关单测和 `git diff --check` 通过。

## 2026-12-06 评审问题复验（#7、#8）

- 挂起短剧首载后连续下拉两次，修复前触发新请求，修复后维持原请求。原请求返回失败后仍可点击重试，已有短剧内容时仍可下拉刷新。
- 在 Android 15 手机模拟器将屏幕设为 840×2200 / 420 dpi（宽 320dp）。搜索结果第一张占位卡片的长条修复前宽 315px，超过 304px 文本列。修复后各行符合列宽和各自的宽度上限，截图确认右侧圆角完整。
- 两条用例在 Android 15 手机和平板的浅色静态和深色动态模式，以及 320dp 手机窄屏上共通过 10 次。截图与日志见 `artifacts/loading-skeleton/review-fixes/`。
- Debug 应用与测试包构建、Android Lint、44 项相关单测和 `git diff --check` 通过。

## 2026-12-06 追番骨架（#9）

- 挂起热门番剧和推荐请求，核对两区同时显示骨架。先返回推荐，确认正文和热门骨架同时可见，再令热门请求失败并点击重试。设备测试同时检查推荐骨架和正文的列数一致，以及搜索和时间表入口可见。
- Android 15 手机、平板分别在浅色动态、深色动态和深色静态下执行，共通过 6 次。截图和日志见 `artifacts/tab-performance/` 下的 `phone/` 和 `tablet/`。

## 2026-12-06 首页骨架期间下拉（#10）

- 挂起首页首载和切换分类的请求，分别连续下拉两次。两种骨架状态都维持原请求，原响应均能结束加载。已有正文的下拉正常发起一次刷新并保留卡片，分类返回空结果后恢复下拉手势。
- Android 15 手机 1080×2400 / 420 dpi、平板 1600×2560 / 320 dpi，各通过浅色动态和深色静态两组测试。截图与日志见 `artifacts/loading-skeleton/home-refresh-regression/`。
- Debug 应用与测试包构建、Android Lint、46 项相关单测和静态差异检查通过。全量 561 项单测中，`FullscreenLockInteractionTest` 有一项在 Robolectric 加载字体资源时抛出 `FileSystemAlreadyExistsException`，单独运行该类也复现。
