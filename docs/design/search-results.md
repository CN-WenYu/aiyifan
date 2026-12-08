# Android 搜索结果卡片

[需求清单](../requirements/search-results.md) · [设备验收](../validation/search-results.md)

Animeko 搜索结果按剧集列表顺序显示预览标签，从 `1` 开始，每张卡片最多显示六个编号。总集数取完整剧集列表的长度。列表为空时收起集数预览和总集数。播放详情使用片源提供的剧集名称。

两个搜索入口共用 [搜索结果卡片](../../app/src/main/res/layout/item_search_result.xml)。预览标签为 40dp × 32dp，文字字号为 12sp，标签间距为 6dp。超出可用宽度时沿用[横向滚动与边缘渐隐](patterns/horizontal-scroll.md)。
