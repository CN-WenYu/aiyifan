package com.aiyifan.app.core.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.widget.HorizontalScrollView
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.google.android.material.tabs.TabLayout

internal class FadingHorizontalRecyclerView(context: Context, attrs: AttributeSet) : RecyclerView(context, attrs) {
    private val edgeFade = HorizontalEdgeFade(this)

    override fun dispatchDraw(canvas: Canvas) {
        edgeFade.draw(canvas) { super.dispatchDraw(canvas) }
    }

    fun smoothCenterItem(position: Int) {
        if (position == NO_POSITION) return
        layoutManager?.startSmoothScroll(object : LinearSmoothScroller(context) {
            override fun calculateDxToMakeVisible(view: View, snapPreference: Int): Int =
                (width - view.left - view.right) / 2
        }.apply { targetPosition = position })
    }
}

internal class FadingHorizontalScrollView(context: Context, attrs: AttributeSet? = null) : HorizontalScrollView(context, attrs) {
    private val edgeFade = HorizontalEdgeFade(this)

    override fun dispatchDraw(canvas: Canvas) {
        edgeFade.draw(canvas) { super.dispatchDraw(canvas) }
    }

    fun smoothCenterChild(child: View) {
        val bounds = Rect(0, 0, child.width, child.height)
        offsetDescendantRectToMyCoords(child, bounds)
        smoothScrollTo(bounds.centerX() - width / 2, scrollY)
    }
}

internal class FadingTabLayout(context: Context, attrs: AttributeSet) : TabLayout(context, attrs) {
    private val edgeFade = HorizontalEdgeFade(this)

    override fun dispatchDraw(canvas: Canvas) {
        edgeFade.draw(canvas) { super.dispatchDraw(canvas) }
    }
}

private class HorizontalEdgeFade(private val viewport: View) {
    private val leftWidth = viewport.resources.getDimension(R.dimen.horizontal_fade_left)
    private val rightWidth = viewport.resources.getDimension(R.dimen.horizontal_fade_right)
    private val leftMask = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        shader = LinearGradient(0f, 0f, leftWidth, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }
    private val rightMask = Paint(leftMask).apply {
        shader = LinearGradient(-rightWidth, 0f, 0f, 0f, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
    }

    inline fun draw(canvas: Canvas, drawContent: () -> Unit) {
        val fadeLeft = viewport.canScrollHorizontally(-1)
        val fadeRight = viewport.canScrollHorizontally(1)
        if (!fadeLeft && !fadeRight) {
            drawContent()
            return
        }

        // The canvas of a native scroll view is in content coordinates, including its scroll offset.
        val left = viewport.scrollX.toFloat()
        val right = left + viewport.width
        val top = viewport.scrollY.toFloat()
        val bottom = top + viewport.height
        val layer = canvas.saveLayer(left, top, right, bottom, null)
        drawContent()
        if (fadeLeft) {
            val mask = canvas.save()
            canvas.translate(left, 0f)
            canvas.drawRect(0f, top, leftWidth, bottom, leftMask)
            canvas.restoreToCount(mask)
        }
        if (fadeRight) {
            val mask = canvas.save()
            canvas.translate(right, 0f)
            canvas.drawRect(-rightWidth, top, 0f, bottom, rightMask)
            canvas.restoreToCount(mask)
        }
        canvas.restoreToCount(layer)
    }
}
