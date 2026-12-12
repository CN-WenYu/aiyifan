package com.aiyifan.app.core.ui

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class SpringSheetFrameLayoutTest {

    @Test
    fun `dragging upward at maximum anchor never stretches sheet past max height`() {
        val context = RuntimeEnvironment.getApplication()
        val surface = FrameLayout(context)
        val scrim = View(context)
        val sheet = SpringSheetFrameLayout(context, scrimOpacity = 0.32f, onRequestDismiss = {})
        sheet.attachChrome(surface, scrim)

        val content = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700)
        }
        sheet.addView(content)
        measureAndLayout(sheet, width = 1080, usableHeight = 2000)

        assertEquals(listOf(700), sheet.currentAnchors())
        assertEquals(700, sheet.height)

        // Dispatch an upward drag of -300px starting inside the sheet
        val downTime = SystemClock.uptimeMillis()
        dispatchRawDrag(sheet, downTime, startY = 1600f, endY = 1300f, steps = 6)
        measureAndLayout(sheet, width = 1080, usableHeight = 2000)

        assertEquals(700, sheet.height)
        assertEquals(0f, surface.translationY, 0.01f)
    }

    @Test
    fun `expanding a collapsed inner section promotes sheet target to expanded content anchor`() {
        val context = RuntimeEnvironment.getApplication()
        val sheet = SpringSheetFrameLayout(context, scrimOpacity = 0.32f, onRequestDismiss = {})
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val header = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1250)
        }
        val collapsible = View(context).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 900)
        }
        container.addView(header)
        container.addView(collapsible)
        sheet.addView(container)

        // Initially 1250px (> 55% of 2000, separation < 88dp*density -> or with 1500px two anchors):
        // Let's set header = 1500px so initial anchors are [1160 (58%), 1500] and sheet starts at 1160!
        header.layoutParams.height = 1500
        measureAndLayout(sheet, width = 1080, usableHeight = 2000)
        assertEquals(listOf(1160, 1500), sheet.currentAnchors())
        assertEquals(1160, sheet.activeAnchorHeight())

        // User clicks to expand collapsible section (+900px -> capped at 90% = 1800px)
        collapsible.visibility = View.VISIBLE
        collapsible.requestSheetExpandForContent(collapsible)
        measureAndLayout(sheet, width = 1080, usableHeight = 2000)

        assertEquals(listOf(1160, 1800), sheet.currentAnchors())
        assertEquals(
            "Expanding inner section must raise active target anchor from half (1160) to max (1800)",
            1800,
            sheet.activeAnchorHeight(),
        )
        assertTrue(sheet.activeAnchorHeight() > 1160)
    }

    @Test
    fun `non-dismissible sheet clamps downward drag at min anchor without requesting dismiss`() {
        val context = RuntimeEnvironment.getApplication()
        val surface = FrameLayout(context)
        val scrim = View(context)
        var dismissRequested = false
        val sheet = SpringSheetFrameLayout(
            context = context,
            scrimOpacity = 0.32f,
            onRequestDismiss = { dismissRequested = true },
        ).apply {
            setDismissible(false)
            attachChrome(surface, scrim)
        }
        sheet.addView(View(context).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700)
        })
        measureAndLayout(sheet, width = 1080, usableHeight = 2000)

        dispatchRawDrag(sheet, SystemClock.uptimeMillis(), startY = 1400f, endY = 1950f, steps = 5)
        measureAndLayout(sheet, width = 1080, usableHeight = 2000)

        assertTrue(!dismissRequested)
        assertEquals(700, sheet.height)
        assertEquals(0f, surface.translationY, 0.01f)
    }

    @Test
    fun `nested scroll shares a single drag between expansion and list scrolling`() {
        val context = RuntimeEnvironment.getApplication()
        val sheet = SpringSheetFrameLayout(context)
        val child = View(context)
        sheet.addView(child, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1800))
        measureAndLayout(sheet, 1080, 2000)
        val type = ViewCompat.TYPE_TOUCH
        sheet.onNestedScrollAccepted(child, child, ViewCompat.SCROLL_AXIS_VERTICAL, type)
        val consumed = IntArray(2)
        sheet.onNestedPreScroll(child, 0, 400, consumed, type)
        assertEquals(400, consumed[1])
        consumed[1] = 0
        sheet.onNestedPreScroll(child, 0, 300, consumed, type)
        assertEquals(240, consumed[1])
        assertTrue(!sheet.onNestedPreFling(child, 0f, 800f))
        consumed[1] = 0
        sheet.onNestedPreScroll(child, 0, 100, consumed, type)
        assertEquals(0, consumed[1])
        sheet.onNestedScroll(child, 0, -160, 0, -80, type, consumed)
        assertEquals(-80, consumed[1])
        measureAndLayout(sheet, 1080, 2000)
        assertEquals(1720, sheet.height)
    }

    private fun measureAndLayout(sheet: SpringSheetFrameLayout, width: Int, usableHeight: Int) {
        sheet.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(usableHeight, MeasureSpec.AT_MOST),
        )
        sheet.layout(0, usableHeight - sheet.measuredHeight, width, usableHeight)
    }

    private fun dispatchRawDrag(
        view: View,
        downTime: Long,
        startY: Float,
        endY: Float,
        steps: Int,
    ) {
        fun ev(action: Int, t: Long, y: Float): MotionEvent =
            MotionEvent.obtain(downTime, t, action, 500f, y, 0)

        ev(MotionEvent.ACTION_DOWN, downTime, startY).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
        for (i in 1..steps) {
            val y = startY + (endY - startY) * (i.toFloat() / steps)
            ev(MotionEvent.ACTION_MOVE, downTime + i * 16L, y).also {
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        }
        ev(MotionEvent.ACTION_UP, downTime + (steps + 1) * 16L, endY).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
    }
}
