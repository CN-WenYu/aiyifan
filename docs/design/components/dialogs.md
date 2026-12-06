# 弹窗容器

[设计入口](../../../DESIGN.md) · [验收记录](../../validation/ui-consistency.md)

## 底部弹层

- Android 使用共享容器，通过 `setAppSheetContent` 提供业务内容。容器最大 640dp，宽屏底部居中。面板背景绘制到屏幕底边，导航栏透明。Android 7 浅色主题在导航按钮后叠加半透明对比度遮罩。容器统一用内容内边距避让导航栏、屏幕开孔和键盘。 [AppBottomSheetDialog](../../../app/src/main/java/com/aiyifan/app/core/ui/AppBottomSheetDialog.kt)
- 内容拥有标题、可滚动列表和关键动作。选择项复用 `createOptionsSheet`，破坏性操作复用 `showDestructiveConfirmation`，下载选择和选集保留专用内容。长内容优先让列表滚动，保持确认或关闭入口可达。可拖动长列表可以显示把手。
- 外部点击、返回和下拖按 Material 行为关闭。需要在退场后打开下一层时使用 `dismissAfter`，连点期间只处理首次确认。播放器全屏横屏抽屉走相同的遮罩与动效基础，按播放器的横屏尺寸、手势和系统栏规则布局。
- Android 官方建议窗口延伸至系统栏并为交互内容应用系统栏和开孔 insets。实现沿用项目已安装的 Material Components 1.12.0。 [Android edge-to-edge](https://developer.android.com/develop/ui/views/layout/edge-to-edge) · [BottomSheetDialog](https://developer.android.com/reference/com/google/android/material/bottomsheet/BottomSheetDialog) · [Material 1.12.0 实现](https://github.com/material-components/material-components-android/blob/1.12.0/lib/java/com/google/android/material/bottomsheet/BottomSheetDialog.java)

## 居中对话框

- Android 使用 [appAlertDialog](../../../app/src/main/java/com/aiyifan/app/core/ui/AppAlertDialog.kt) 构建需要中断当前流程的短确认和进度提示。共享主题统一内容区颜色、圆角、遮罩和操作样式。具体业务只填标题、说明、动作或进度内容。
- 为取消和确认设置清晰的动作名。取消遵循业务原有语义。需要在旋转或进程重建后保留的流程由调用方通过生命周期或 DialogFragment 管理。 [Android 对话框指南](https://developer.android.com/develop/ui/views/components/dialogs)
