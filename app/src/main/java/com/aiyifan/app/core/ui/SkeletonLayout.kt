package com.aiyifan.app.core.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

class SkeletonLayout(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val pulse = ObjectAnimator.ofFloat(this, View.ALPHA, 1f, 0.65f).apply {
        duration = 850L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && animatorsEnabled()) {
            if (!pulse.isStarted) pulse.start()
        } else {
            stopPulse()
        }
    }

    override fun onDetachedFromWindow() {
        stopPulse()
        super.onDetachedFromWindow()
    }

    private fun animatorsEnabled(): Boolean = if (Build.VERSION.SDK_INT >= 26) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

    private fun stopPulse() {
        pulse.cancel()
        alpha = 1f
    }
}
