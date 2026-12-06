package com.aiyifan.app.core.ui

import android.animation.ValueAnimator
import android.os.Build
import android.view.View
import android.view.animation.PathInterpolator

internal fun panelMotionEnabled() =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

internal val panelEasing = PathInterpolator(0.23f, 1f, 0.32f, 1f)

internal class PanelMotion(
    private val surface: View,
    private val scrim: View,
    private val sideways: Boolean,
    private val scrimOpacity: Float,
) {
    fun enter() {
        if (!panelMotionEnabled()) {
            scrim.alpha = scrimOpacity
            return
        }
        if (sideways) surface.translationX = surface.width.toFloat()
        else surface.translationY = surface.height.toFloat()
        animate(0f, scrimOpacity, 280L)
    }

    fun exit(onEnd: () -> Unit) {
        if (!panelMotionEnabled() || !surface.isLaidOut) {
            onEnd()
            return
        }
        val distance = if (sideways) surface.width.toFloat() else surface.height.toFloat()
        animate(distance, 0f, 225L, onEnd)
    }

    fun cancel() {
        surface.animate().cancel()
        scrim.animate().cancel()
    }

    private fun animate(offset: Float, opacity: Float, duration: Long, onEnd: (() -> Unit)? = null) {
        cancel()
        val movement = if (sideways) surface.animate().translationX(offset) else surface.animate().translationY(offset)
        scrim.animate().alpha(opacity).setDuration(duration).setInterpolator(panelEasing).start()
        movement.setDuration(duration).setInterpolator(panelEasing).withEndAction(onEnd).start()
    }
}
