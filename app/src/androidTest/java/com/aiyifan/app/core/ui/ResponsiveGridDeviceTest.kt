package com.aiyifan.app.core.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aiyifan.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResponsiveGridDeviceTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun gridSpansFollowAvailableWidth() {
        val recycler = RecyclerView(context)
        val grid = GridLayoutManager(context, 2)
        recycler.layoutManager = grid
        recycler.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                object : RecyclerView.ViewHolder(View(parent.context)) {}

            override fun getItemCount(): Int = 20
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
        }
        recycler.fitGridSpansToWidth(grid, R.dimen.home_video_card_min_width, maxSpans = 6)

        val container = FrameLayout(context).apply { addView(recycler) }

        measure(container, dp(360))
        assertEquals("手机竖屏应保持 2 列", 2, grid.spanCount)

        measure(container, dp(800))
        assertTrue("平板宽度应增加列数，实际 ${grid.spanCount}", grid.spanCount > 2)

        measure(container, dp(2000))
        assertEquals("超大宽度受 maxSpans 限制", 6, grid.spanCount)
    }

    private fun measure(container: FrameLayout, widthPx: Int) {
        container.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(800), View.MeasureSpec.AT_MOST),
        )
        container.layout(0, 0, widthPx, container.measuredHeight)
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
