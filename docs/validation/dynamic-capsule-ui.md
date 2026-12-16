# 悬浮舱（Dynamic Capsule）全应用 UI 验收记录

关联需求清单：[dynamic-capsule-ui.md](../requirements/dynamic-capsule-ui.md) · 设计基准：[dynamic-capsule-ui.md](../design/dynamic-capsule-ui.md)

## 2026-12-16 首页轮播 #5 与详情操作栏 #9

- Pixel 6（API 36，1080×2400），手机 420 dpi，临时调至 260 dpi 模拟 665dp 平板宽度，已恢复。浅深色首页截图位于 `artifacts/banner-player/{phone,tablet}-{light,dark}-home.png`。详情操作栏见[播放详情复验](player-detail.md)。
- 从第 5 张右侧预览左滑到第 1 张，从左侧预览右滑回第 5 张。再从标题、指示点、中心海报分别横滑，依次到第 1、5、1 张。依次见同目录 `last.png`、`right-card.png`、`left-card.png`、`title.png`、`indicator.png`、`poster.png`。
- 按住标题 5.5 秒并松开，仍在第 1 张，随后每隔约 5 秒切换到第 2、3 张。见 `hold.png`、`released.png`、`auto1.png`、`auto2.png`。切换底部标签及滚出视口各超过 5 秒，返回时仍在原页，随后继续轮播。见 `back-tab.png`、`resume-tab.png`、`back-scroll.png`、`resume-scroll.png`。
- 竖滑列表、下拉刷新及点击海报进入详情通过，见 `scroll.png`、`refresh.png`、`tap.png`。Debug 构建、首页轮播策略与布局单测通过，Lint 0 错误、139 条警告。

## 检查环境

- Android 设备：`1C082FDF6007Z9`（Google Pixel 6，Android 15 / API 35，1080×2400）
- 交互与截图工具：当前工具集中未注册 `mobile-mcp`，故改用 `adb` 执行安装、启动、`uiautomator dump` 控件定位、真实点击导航与 `screencap` 实机截图检查。
- HarmonyOS 环境：Node.js v22 可用；本机未安装 DevEco Studio / `hvigorw`，无法执行 HAP 编译与 HarmonyOS 设备运行。

## 各类验证结果（分项报告）

1. **Android Debug 编译**：`ANDROID_HOME="$HOME/Library/Android/sdk" sh gradlew :app:assembleDebug --console=plain` → **通过**（`BUILD SUCCESSFUL`）。
2. **Android Lint**：`ANDROID_HOME="$HOME/Library/Android/sdk" sh gradlew :app:lintDebug --console=plain` → **通过**（`BUILD SUCCESSFUL`，0 Error）。
3. **Android 本地单元测试**：
   - UI / 主题 / 布局契约单测（`com.aiyifan.app.core.ui.*`、`HomeLayoutContractTest`、`DownloadLayoutContractTest`、`MineLayoutTest` 等非 Robolectric 用例）：**84/84 全部通过**（含更新后的悬浮舱深色 Token、3 列海报网格、悬浮舱底栏与详情页 WCAG 对比度契约）。
   - 全量 `:app:testDebugUnitTest` 中，24 个依赖 Robolectric Android SDK 沙箱的用例因本机 `/Users/admin/.m2` 指向不存在的外置盘路径（`/Volumes/Mobile-Hard-Disk/Applications/工具目录/.m2`）且未配置 `ROBOLECTRIC_DEPS_DIR` 而抛出 `MavenDependencyResolver` `FileAlreadyExistsException`，属本机环境阻塞，非本次代码回归。
4. **HarmonyOS 单元测试**：`node --test "HarmonyOS/tests/*.test.cjs"` → **5/5 通过**（含新增 `theme.test.cjs` 校验浅/深色 Token 与悬浮舱配置）。
5. **Android 真机浅/深色全路径视觉验收（Pixel 6, API 35）**：
   - **深色模式路径**：启动进入首页 → 底部悬浮舱切换短剧 → 追番 → 下载 → 我的 → 点击右上「主题」胶囊呼出弹簧底栏弹层。
     - 首页：暖色微光 3D 透视轮播、统一顶栏与横向渐隐分类 Tabs、3 列海报卡片（右上评分胶囊+左下状态胶囊）、深色独立材质悬浮舱 + 橙色搜索 FAB 均与原型一致。
     - 短剧 / 追番：统一顶栏 + 分类 Tabs + 3 列海报布局与边缘渐隐正常。
     - 下载：空态圆角图标块与品牌橙 CTA 居中对齐。
     - 我的：标准顶栏 + 右上主题胶囊 + 22dp 圆角剧照画框 + 2×2 宫格 + 胶囊设置组对齐。
     - 主题底栏弹层：深色面板 `#16181E`、24dp 顶部圆角、品牌橙选中态正常。
   - **浅色模式路径**：在主题弹层点击「浅色模式」切换 → 我的 → 首页 → 点击悬浮舱搜索 FAB 进入搜索页 → 返回首页点击右上全部分类格钮进入分类导航页 → 返回首页点击首张影片卡片进入视频播放详情页。
     - 首轮截图发现 2 处视觉问题并已即时修复复检：
       1. 详情页四键操作行中「听视频」因按钮默认水平内边距过宽折行 → 在 `EpisodeActionButton` 中收紧 `paddingStart/End=6dp`、`iconPadding=4dp`、`maxLines=1`，复检截图四键单行居中对齐。
       2. 首页悬浮舱下方滚动列表渐隐高度偏短（`56dp`）导致底部卡片文字在悬浮舱下方仍清晰可见 → 将 `vertical_fade_bottom_root` 调整为 `104dp`，复检截图内容在悬浮舱区域平滑消隐。
     - 分类导航页：3 行内联横向滚动筛选 Tabs（带右缘渐隐）+ 居中「展开更多筛选 ▾」+ 3 列海报网格验收通过。
     - 播放详情页：竖屏顶栏仅保留返回/小窗/更多（无重复听视频图标），下方四键单行排列、选集横滑轨验收通过。
   - **第二轮视觉与动效深度对齐复检（v3 实机截图）**：
     - 首页 3D 透视轮播：三卡交叠 CoverFlow 景深（`±22°` 旋转 + `0.83` 缩放）、居中卡左上橙色徽章 + 右下 32dp 橙色播放圆钮（随居中权重淡入缩放）、顶部径向氛围光过渡（`450ms`）、动态拉长胶囊指示点（`6dp ↔ 18dp`）、圆角表面继续观看卡片（底边 3dp 橙色进度条 + 右下时间胶囊）浅/深色均验收通过。
     - 顶栏与全站微动效：全部分类图标按钮升级为圆形表面+1dp 描边按钮；海报封面补齐 1dp 边框；列表交错弹性上浮入场（含切换分类重置）、悬浮舱/FAB/卡片按压缩放反馈、Tab 切换淡入与分类折叠 `TransitionManager` 过渡均已接入并复检通过。
     - 番剧探索页：新增 `1.35:1` 双快捷入口卡（新番时间表 / 热度排行）与 `224×138dp` 横向宽图热门番剧卡（带右上渐隐、左上橙色精选角标与底部渐变标题），浅/深色均验收通过。
     - 我的页与底部弹层：剧照画框暂停钮升级为品牌橙圆钮；`AppBottomSheet` 通用单选/操作底栏全面升级为 `38×4dp` 顶部拖拽把手 + 标题分割线 + `10dp` 圆角选项卡片（选中态品牌橙淡底与描边），浅色主题弹层实机截图验收通过。
     - UI 契约单测 8 个测试套件（`ThemeResourceContractTest`、`ThemePolishContractTest`、`ThemeStyleContractTest`、`ResponsiveGridContractTest`、`VideoCardLayoutTest`、`HomeLayoutContractTest`、`DownloadLayoutContractTest`、`MineLayoutTest`）全部通过，`:app:lintDebug` 与 HarmonyOS 5/5 单测全部通过。

## 未验证范围说明

- Android `w600dp` 平板实体设备视觉截图（当前仅连接手机设备 Pixel 6；`#17` 已在 `TabletTest` `w600dp` API 35 模拟器补齐验证）。
- Android 播放页全屏横屏与右侧抽屉真机截图。
- Android 24 个 Robolectric 沙箱单测（受本机失效 `~/.m2` 软链阻塞）。
- HarmonyOS HAP 编译打包与真机/模拟器运行（本机缺少 DevEco Studio / `hvigorw`）。

## #17 下载任务入口卡整槽上下翻滚与混合状态复验（2026-12-16）

- **工具与设备说明**：当前会话未注册 `mobile-mcp`，按规则改用 `adb` + `uiautomator dump` + `screencap` 在本机已有模拟器 `PocketTools`（手机 `1080×2400 @ 420dpi`，API 35）与 `TabletTest`（平板 `1600×2560 @ 320dpi` / `w600dp`，API 35）完成端到端路径验证，验证完毕后已关闭模拟器释放资源。
- **构建与静态检查**：
  - 本地单测：`DownloadQueueEntryPresentationTest`、`DownloadLayoutContractTest`、`DownloadLibraryPresentationTest`、`DownloadBatchTest`、`ThemeResourceContractTest`、`ThemeStyleContractTest` **全部通过**。
  - 编译与 Lint：`:app:assembleDebug`、`:app:lintDebug` **均 `BUILD SUCCESSFUL`（0 Error）**。
- **实机操作路径与视觉验收**：
  1. **手机浅色多并发轮播**：启动应用 →「我的」开启移动网络下载并设同时下载数为 `3 个任务` →「首页 → 电视剧 → 梦响年代」勾选 5 集发起下载 → 切至「下载」页，连续抓拍 `artifacts/download-queue-ticker/phone/{light-slot-1,light-slot-2}.png`，确认标题行展示 `下载任务 [3 项进行中]` 与右侧等宽 `1/3 · 共 5 项` → `2/3 · 共 5 项`，下方「剧名·集数 + 百分比 + 3dp 橙色进度条」整槽平滑上翻且卡片高度零跳变。
  2. **手机深色全周期轮播与单集完成出队**：在「我的 → 主题」切至深色模式返回「下载」页，连续抓拍 `dark-slot-{1,2,3}.png`：`1/3 · 共 5 项`（03 集 79%）→ `2/3 · 共 5 项`（02 集 94%）→ 02 集完成自动沉入下方「已下载影片」且排队项补位，平滑过渡至 `3/3 · 共 4 项`（01 集 83%）。
  3. **1.35× 系统大字号、二级页跳转、未知长度暂停态与失败态**：开启 `font_scale=1.35` 后批量添加《火场追凶》9 集，`dark-font135-active.png` 确认顶栏与整槽进度条在大字号下无折行或裁切；点击入口卡进入 `DownloadsActivity`（`downloads-activity.png`）暂停后返回，`dark-paused-unmeasured.png` 确认尚未拿到总长度的任务保持 `3dp` 底轨定高且隐藏右侧虚假 `0%`；纯失败态 `dark-failed-only.png`（`[1 项失败]` + `失败 · 15%` + 红色进度轨）及活跃与失败并存态 `dark-mixed-failed.png`、`light-mixed-failed.png`（`[2 项进行中] [1 项失败]` + `1/2`）均验证通过；在 `360dp + 1.35×` 极端窄屏大字号下（`narrow-360dp-font135-mixed.png`），`ConstraintLayout + Flow` 自动将 `[1 项失败]` 换至次行左对齐，全部标题与角标完整可读零裁切。
  4. **平板 `w600dp` 浅/深色侧边 Rail 适配**：在 `TabletTest` 默认 2 任务并发下，深色 `artifacts/download-queue-ticker/tablet/tablet-dark-slot-{1,2}.png` 与浅色 `tablet-light-slot-{1,2}.png` 均确认 `1/2` → `2/2` 整槽翻滚、居左紧凑胶囊链与 `24dp` 宽屏列宽基线对齐。
  5. **无障碍与异常分支单测覆盖**：`DownloadQueueEntryPresentationTest` 额外验证了实时百分比刷新不重复触发 `contentDescription` 变更、`PageOnly` 下保留播报 `共 T 项` 及元数据损坏降级。
