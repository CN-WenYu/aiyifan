# 横向滚动与边缘渐隐


适用于一屏可显示多项的横向列表、标签栏、筛选条、卡片轨道、表格和工具栏。分页轮播和图片浏览保持整页手势，固定标签栏按固定布局验收。

- 物理左侧 16dp，右侧 22dp。内容从内侧完全显示线性过渡到外侧完全透明，由所在容器的背景透出。有更多内容的一侧才显示渐隐。首尾刚好可见或内容无需横滑时，对应侧完全显示。
- 保留手动滚动与点击热区。渐隐只参与绘制，父层内边距不得裁掉渐隐区域。
- 对有持久选中项的组件，用户选中时平滑将该项移向视口中心，滚动范围由容器限制。数据更新、播放进度或其他状态刷新保留当前视口。纯浏览条带的卡片可直接打开详情。
- Android 复用 `FadingHorizontalScrollView`、`FadingHorizontalRecyclerView` 或 `FadingTabLayout`。前两者用 `smoothCenterChild` 或 `smoothCenterItem` 居中，Material 标签栏沿用自带居中。
- 设备验收覆盖无需滚动、首端、中间、末端、两侧点击后的居中，以及滚动后刷新数据。检查浅色、深色和受影响屏幕尺寸。

共享实现见 [HorizontalEdgeFade.kt](../../../app/src/main/java/com/aiyifan/app/core/ui/HorizontalEdgeFade.kt)，Android 运行时宽度取自 [dimens.xml](../../../app/src/main/res/values/dimens.xml) 的 `horizontal_fade_left` 和 `horizontal_fade_right`。复验步骤见[横向滚动验收记录](../../validation/horizontal-scroll.md)。
