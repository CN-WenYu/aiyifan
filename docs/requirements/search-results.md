# Android 搜索结果

[设计规格](../design/search-results.md) · [设备验收](../validation/search-results.md)

| 编号 | 用户原意 | 状态 | 代码位置 | 验收证据 |
| --- | --- | --- | --- | --- |
| #1 | Animeko 搜索结果的集数预览与爱壹帆源的显示一致，只显示 `1 2 3 …` | 已验收 | `SearchResultPresentation.from` | [Pixel 7a 截图与复验结果](../validation/search-results.md#1-验收结果) |
| #2 | 追番搜索在当前片源查无结果、失败或超时时自动尝试其他片源，命中后切换顶部片源并继续优先使用 | 已验收 | `AnimeCatalog.searchWithFallback`、`SearchActivity` | [Pixel 7a 截图与复验结果](../validation/search-results.md#2-追番搜索自动换源) |
| #3 | 追番搜索切换片源时，搜索页顶部片源立即跟随当前请求 | 已验收 | `SearchActivity` | [模拟器截图与复验结果](../validation/search-results.md#3-加载中同步片源标签) |
