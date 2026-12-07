# 整库审查修复复验

对应[需求清单](../requirements/review-reliability.md)。

## Android

- `bash gradlew :app:assembleDebug :app:lintDebug` 通过。使用本地 Robolectric SDK JAR 运行 `:app:testDebugUnitTest`，588 项通过 583 项，5 项新增回归均通过。失败与审查基线相同，分别为 `ResponsiveGridContractTest` 的 1 项、`ThemePolishContractTest` 的 2 项、`VideoCardLayoutTest` 的 1 项，以及 `FullscreenLockInteractionTest` 的 Robolectric 初始化异常。
- #1 在 PocketTools 手机模拟器（API 35、1080×2400、深色）安装本轮 APK。停止应用进程后，用 `adb shell am start -W -n com.aiyifan.app/.feature.startup.StartupActivity --ez openDownloads true` 注入通知的启动目的地。确认冷启动前台为下载页，系统返回后前台为首页。从通知入口到启动页的参数传递由 Robolectric 验证。模拟器截图位于本地 `artifacts/review-reliability/android-api35-downloads-cold-start.png` 和 `artifacts/review-reliability/android-api35-downloads-back-home.png`。
- 设备待验证路径包括从通知栏实际点击、下载合集针对前一集续播、以及播放时断开有线或蓝牙耳机。

## HarmonyOS 与资源工具

- `node --test "HarmonyOS/tests/*.test.cjs"` 在 Node.js 22.23.5 下通过 3 组。覆盖有效空目录、无匹配和超过 12 个搜索结果、播放地址解析、第 201 个收藏及 0 秒续播记录。
- 模拟系统网络和文件 API，首次配置请求失败后下一次成功使用远端配置。强制刷新获得新播放地址。旧 Preferences 数据可读，原子替换失败后原收藏完整，重试和并行提交均保留记录。
- 本机缺少 DevEco Studio 和 HarmonyOS SDK。HAP 构建、ArkUI 播放器后台与拖动事件、真实文件迁移，以及手机和平板的浅深色界面待在 HarmonyOS 上复验。
- #8 在临时目录用仓库源图运行 `python3 tools/prepare_mine_header_images.py`，结果只包含 001、095、188 三张内置头图。旧生成副本被清理，其他文件保留。模拟下载响应连续返回 HTTP 503，脚本保存进度与失败清单并退出 1。

## 审查回归复验

- #4 在 `VideoPlaybackControllerTest` 中模拟播放返回 HTTP 403，重选时请求新地址。模拟无 HTTP 状态、HTTP 429 和 503，重选使用播放器已解析的地址，片源解析服务未收到额外请求。
- #7 用 `node --test HarmonyOS/tests/personal-store.test.cjs` 延迟文件替换。读取等待已排队的两笔写入，完成后同时看到新收藏和 0 秒进度。写入失败后读取上次提交成功的收藏。HarmonyOS 实机复验可在新增收藏或拖回 0 秒后立即返回「我的」，检查列表随提交结果更新。
