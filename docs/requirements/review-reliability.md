# 整库审查修复

范围为已确认的 P2 和 P3。界面沿用项目设计规范和现有平台组件。

| 编号 | 预期行为 | 状态 | 位置 | 验收证据 |
| --- | --- | --- | --- | --- |
| #1 | Android 下载合集按所选集数续播，打开冷启动下载通知后进入下载页并保留返回首页的路径 | 已修 | `VideoPlayerActivity`、`DownloadsActivity`、`StartupActivity` | API 35 冷启动路由与返回截图。按集真实续播待设备复验 |
| #2 | Android 历史读取失败时仍可浏览首页，配置网络故障时可以使用默认地址 | 已修 | `HomeFragment`、`RemoteConfigResolver` | 静态检查和 DNS 回归 |
| #3 | Android 分类导航和短剧分页在过滤或去重后仍可继续加载服务端下一页 | 已修 | `ChannelNavigationRepository`、`ShortDramaPageParser` | 分页回归 |
| #4 | Android 普通剧集的地址失效时重选会刷新地址，临时播放故障后重试当前地址，耳机断开时暂停。HarmonyOS 重选播放失败的剧集时重新解析地址 | 已修 | `VideoPlaybackController`、`LocalVideoPlayerActivity`、`VideoPage` | 地址刷新和临时故障重试回归。耳机断开及双端实际播放待设备复验 |
| #5 | HarmonyOS 配置临时不可用时可以重试，目录成功但无内容时显示「暂无内容」 | 已修 | `HomeRepository`、`MainPage` | 本地逻辑与模拟网络，界面待设备复验 |
| #6 | HarmonyOS 搜索结果全部可浏览，无匹配时在结果区显示提示。沿用现有 16vp 页面边距和浅深色次要文字 | 已修 | `MainPage` | 搜索逻辑测试，界面待设备复验 |
| #7 | HarmonyOS 隐藏详情时停止自动播放，明确拖至 0 秒后保存进度，收藏超过 200 项和写入失败后重试时保留用户数据。返回「我的」时等待已排队的写入并加载最新记录 | 已修 | `VideoPage`、`MainPage`、`PersonalStore`、`RecordPolicy` | 记录规则与模拟写入测试，播放生命周期和真实存储待设备复验 |
| #8 | HarmonyOS 逻辑测试在受支持 Node.js 上可直接运行，头图脚本仅生成内置头图，资源下载部分失败时返回非零退出码 | 已验收 | `HarmonyOS/tests`、`tools/prepare_mine_header_images.py`、`image/download_52dmeme.py` | Node.js 22.23.5、真实源图和模拟下载错误 |

复验方法、实际结果及截图见[复验记录](../validation/review-reliability.md)。
