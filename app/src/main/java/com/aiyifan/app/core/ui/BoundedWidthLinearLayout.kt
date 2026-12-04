package com.aiyifan.app.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import com.aiyifan.app.R

/**
 * 宽度随内容自适应、但夹在 [episode_card_min_width, episode_card_max_width] 之间的容器。
 *
 * 为什么不用 `android:maxWidth`：那个属性只对 TextView / ImageView 生效，
 * 写在 LinearLayout 上会被直接忽略。之前卡片随长标题一路撑到 282dp，
 * 同一行里一会儿宽一会儿窄，就是因为它根本没被夹住。
 *
 * 为什么不用 `wrap_content` 硬套：RecyclerView 的横向轨按 wrap_content 测量时，
 * 子项的自然宽度可能就是上限之外的值，只能在这里量完再定。
 *
 * 测量两次：先按未指定规格量出内容的自然宽度，再按夹过的宽度精确重测。
 * 这样短序号收到下限、长标题停在上限，中间的自然宽度原样保留。
 */
class BoundedWidthLinearLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val minWidthPx = context.resources.getDimensionPixelSize(R.dimen.episode_card_min_width)
    private val maxWidthPx = context.resources.getDimensionPixelSize(R.dimen.episode_card_max_width)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        super.onMeasure(unspecified, heightMeasureSpec)
        val natural = measuredWidth
        val bounded = natural.coerceIn(minWidthPx, maxWidthPx)
        val finalSpec = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.EXACTLY -> widthMeasureSpec
            MeasureSpec.AT_MOST -> MeasureSpec.makeMeasureSpec(
                bounded.coerceAtMost(MeasureSpec.getSize(widthMeasureSpec)),
                MeasureSpec.EXACTLY,
            )
            else -> MeasureSpec.makeMeasureSpec(bounded, MeasureSpec.EXACTLY)
        }
        super.onMeasure(finalSpec, heightMeasureSpec)
    }

    /** 供外层读取真实宽度上限，避免把常量散在别处。 */
    companion object {
        @Suppress("unused")
        fun maxWidthOf(view: View): Int =
            view.resources.getDimensionPixelSize(R.dimen.episode_card_max_width)
    }
}
