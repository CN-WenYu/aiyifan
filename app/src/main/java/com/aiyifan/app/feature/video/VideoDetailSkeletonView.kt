package com.aiyifan.app.feature.video

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

class VideoDetailSkeletonView(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val pulse = ObjectAnimator.ofFloat(this, View.ALPHA, 1f, 0.65f).apply {
        duration = 850L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            if (!pulse.isStarted) pulse.start()
        } else {
            stopPulse()
        }
    }

    override fun onDetachedFromWindow() {
        stopPulse()
        super.onDetachedFromWindow()
    }

    private fun stopPulse() {
        pulse.cancel()
        alpha = 1f
    }
}
