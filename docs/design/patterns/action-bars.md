# 操作栏与分组

适用于页面顶栏、底部工具栏、播放器工具栏和单独的按钮组。页面标题描述当前位置，返回与退出负责导航，编辑、完成和菜单靠近它们作用的内容或工具栏尾部。顶栏信号和正文依同一内容列定位。固定尾部控件优先有独立空间，超出可用宽度的次要工具可横向滚动。 [Android App bars](https://developer.android.com/develop/ui/compose/components/app-bars)

| 关系 | 默认尺寸和做法 |
| --- | --- |
| 同一内容中的文字、标识或辅助信息 | 4dp 左右 |
| 同组独立按钮 | 相邻热区留 8dp，可见控件沿同一基线排列 |
| 独立操作组或正文起止边缘 | 通常留 16dp。并排时为每组留出足够宽度 |
| 独立内容块 | 通常留 24dp。标题到所属内容的距离小于与上一块的距离 |
| Android 常规按钮 | 热区至少 48dp × 48dp。极小播放浮窗的尺寸按对应播放器规格处理 |

下载库、下载合集和下载任务的「编辑／完成」复用 `Widget.Aiyifan.TopBarAction`。标题栏尾侧沿正文列的 16dp 边距定位，用 12dp 内边距承载触控区域，外层用 -12dp 尾侧布局边距补偿。下载编辑工具栏共享等宽操作、内容区边距和触控间隙。 [顶部动作实现](../../../app/src/main/res/values/action_bar_styles.xml) · [视觉对齐](button-alignment.md) · [Android 触控目标](https://developer.android.com/guide/topics/ui/accessibility/apps#touch-targets)

## Android 主页面

- 系统栏安全区由主容器处理。常规顶栏从安全区下方起排，最小高度为 56dp，标题使用 20sp 并垂直居中。首页以 44dp 圆形品牌图标作为页首标识。
- 标题、品牌图标、分类横滑轨的起始选项及正文的可见边缘沿同一内容列。内容列在主容器起止侧各留 16dp，平板以侧栏外的内容容器为基准。
- 首页、短剧、追番共用搜索和历史图标组。48dp 热区之间留 8dp，图标组锚定尾侧，追番的独立分类入口排在组前。透明图标的可见边缘按正文对齐，有描边的按钮以外框对齐。
- 正文边距按可见边缘验收。标准海报和占位骨架由网格留 10dp、卡片留 6dp，共同对齐到 16dp。全宽横幅和区段标题补齐网格单元的 6dp 边距。全幅封面头图延伸到容器边缘，其下的常规正文仍沿 16dp 内容列。

[主页面布局样式](../../../app/src/main/res/values/action_bar_styles.xml) · [边距尺寸](../../../app/src/main/res/values/dimens.xml)

HarmonyOS 采用 vp，相关操作留 8vp，页面边缘与独立组通常留 16vp，内容块通常留 24vp。标题、主题动作和影片详情按钮由 ArkUI 的容器内边距、间距和最小尺寸控制。 [ArkUI 尺寸约束](https://github.com/openharmony/docs/blob/master/en/application-dev/reference/apis-arkui/arkui-ts/ts-universal-attributes-size.md)

验收时检查热区边界、最窄窗口、大字号，以及操作显隐前后标题和正文的对齐。 [界面工作流](../../conventions/ui-workflow.md)
