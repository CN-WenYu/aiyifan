package com.aiyifan.app.core.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator

/**
 * 全应用统一 4 级按压物理反馈分级（对齐预览 `theme-motion.css`）：
 * - 统一使用可随时打断的快速 Ease-Out 曲线（140ms，`cubic-bezier(0.23, 1, 0.32, 1)`）；
 * - 禁用态或不可点击态不触发缩放与压实反馈；
 * - 开启系统减弱动画时取消缩放位移，降级为柔和透明度压实（0.78）。
 */
internal enum class PressFeedbackTier(
    val pressedScale: Float,
    val pressedAlpha: Float,
) {
    /** Tier A：圆形 / 紧凑图标按钮（28–60dp），如返回钮、搜索圆钮、全部分类、播放器/听视频/任务控制圆钮 */
    ICON(pressedScale = 0.90f, pressedAlpha = 0.90f),

    /** Tier B：标准胶囊 / 主次 CTA / 导航项 / 分类标签 / 选集格 / 排序编辑钮 */
    BUTTON(pressedScale = 0.96f, pressedAlpha = 0.94f),

    /** Tier C：轻量文字链 / 折叠开关 / 长按浮起上下文菜单项 */
    LINK(pressedScale = 0.97f, pressedAlpha = 0.76f),

    /** Tier D：宽入口卡 / 选项卡 / 设置行 / 非左滑列表卡片 */
    CARD(pressedScale = 0.985f, pressedAlpha = 1f),
}

/**
 * 为按钮或可点击视图挂载全应用统一的按压物理反馈。
 * 左滑移除容器内的主卡片与移除按钮禁止挂载按压缩放（避免与横滑位移或圆角缝隙冲突）。
 */
@SuppressLint("ClickableViewAccessibility")
internal fun View.attachPressFeedback(tier: PressFeedbackTier = PressFeedbackTier.BUTTON) {
    var pressed = false
    var restingAlpha = 1f
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!v.isEnabled || !v.isClickable) return@setOnTouchListener false
                if (!pressed) restingAlpha = v.alpha
                pressed = true
                v.animate().cancel()
                if (isMotionEnabled(v.context)) {
                    v.animate()
                        .scaleX(tier.pressedScale)
                        .scaleY(tier.pressedScale)
                        .alpha(restingAlpha * tier.pressedAlpha)
                        .setDuration(PRESS_DURATION_MS)
                        .setInterpolator(PRESS_EASE)
                        .start()
                } else {
                    v.alpha = restingAlpha * REDUCED_MOTION_ALPHA
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!pressed) return@setOnTouchListener false
                pressed = false
                v.animate().cancel()
                if (isMotionEnabled(v.context)) {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(restingAlpha)
                        .setDuration(PRESS_DURATION_MS)
                        .setInterpolator(PRESS_EASE)
                        .start()
                } else {
                    v.scaleX = 1f
                    v.scaleY = 1f
                    v.alpha = restingAlpha
                }
            }
        }
        false
    }
}

private const val PRESS_DURATION_MS = 140L
private const val REDUCED_MOTION_ALPHA = 0.78f
private val PRESS_EASE = PathInterpolator(0.23f, 1f, 0.32f, 1f)
