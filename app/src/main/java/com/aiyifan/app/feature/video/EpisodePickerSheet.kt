package com.aiyifan.app.feature.video

import android.content.Context
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.ui.EpisodeAdapter
import com.aiyifan.app.core.ui.createAppBottomSheet
import com.aiyifan.app.core.ui.setAppSheetContent
import com.aiyifan.app.core.ui.setupPageSystemBars
import com.aiyifan.app.databinding.SheetEpisodePickerBinding
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * 全部集数弹窗：一次看全，点一集就切过去。
 *
 * 横向轨的代价是集数一多就要滑很久，所以详情页保留这个出口。
 *
 * 列数按弹窗真实宽度算，不按屏幕宽度——平板上弹窗限宽 640dp，
 * 用屏幕宽度会多算出一倍的列。
 */
internal object EpisodePickerSheet {

    fun show(
        context: Context,
        detail: VideoDetail,
        currentEpisode: Episode?,
        downloadedKeys: Set<String>,
        onSelect: (Episode) -> Unit,
    ): BottomSheetDialog {
        val sheet = context.createAppBottomSheet()
        val binding = SheetEpisodePickerBinding.inflate(LayoutInflater.from(sheet.context))
        val episodes = detail.episodes
        val titled = detail.hasTitledEpisodes

        binding.title.text = context.getString(R.string.episode_picker_title, episodes.size)
        binding.subtitle.text = listOfNotNull(detail.title, detail.updateMsg).filter { it.isNotBlank() }.joinToString(" · ")
        binding.meta.text = context.getString(
            R.string.episode_picker_meta,
            episodes.size,
            episodes.count { it.episodeKey in downloadedKeys },
        )
        binding.closeButton.setOnClickListener { sheet.dismiss() }

        val adapter = PickerAdapter(episodes, currentEpisode, downloadedKeys, titled) { episode ->
            sheet.dismiss()
            onSelect(episode)
        }
        binding.episodeGrid.layoutManager = GridLayoutManager(context, EpisodePickerLayout.columns(context, titled))
        binding.episodeGrid.adapter = adapter
        // 列数跟着弹窗宽度走：旋转、分屏、平板重排都会触发。
        binding.episodeGrid.addOnLayoutChangeListener { view, _, _, right, _, _, _, _, _ ->
            val recycler = view as? RecyclerView ?: return@addOnLayoutChangeListener
            val width = right - recycler.paddingLeft - recycler.paddingRight
            val density = recycler.resources.displayMetrics.density
            val columns = EpisodePickerLayout.columnsFor(
                widthPx = width,
                titled = titled,
                density = density,
                // 布局监听按真实列宽算，设备上限必须和 columns() 用同一个。
                maxColumns = if (titled) {
                    EpisodePickerLayout.titledMaxColumns()
                } else {
                    EpisodePickerLayout.untitledMaxColumns(recycler.context)
                },            )
            val manager = recycler.layoutManager as? GridLayoutManager ?: return@addOnLayoutChangeListener
            if (manager.spanCount != columns) {
                manager.spanCount = columns
                // 只改 spanCount 不够：条目数没变，RecyclerView 不会重新绑定已缓存的
                // ViewHolder，它们还按旧列数拿 position，界面上就会出现「10、12、11」这种乱序。
                recycler.adapter?.notifyDataSetChanged()
            }
        }

        sheet.setAppSheetContent(binding.root)
        // 与下载弹窗同一套顺序：先 show 再设系统栏，否则 window 还没挂上，
        // setupPageSystemBars() 拿不到 decorView。之前漏了 show()，点按钮完全没反应。
        sheet.show()
        sheet.window?.setupPageSystemBars()
        // 高度要在 show 之后算：此时才拿得到弹窗的真实可用高度。
        binding.episodeGrid.post {
            binding.episodeGrid.layoutParams = binding.episodeGrid.layoutParams.apply {
                height = EpisodePickerLayout.gridHeight(
                    density = context.resources.displayMetrics.density,
                    spots = episodes.size,
                    columns = (binding.episodeGrid.layoutManager as? GridLayoutManager)?.spanCount
                        ?: EpisodePickerLayout.columns(context, titled),
                    titled = titled,
                    availableHeight = sheet.window?.decorView?.height ?: context.resources.displayMetrics.heightPixels,
                )
            }
        }
        return sheet
    }

    private class PickerAdapter(
        private val episodes: List<Episode>,
        private val current: Episode?,
        private val downloadedKeys: Set<String>,
        private val titled: Boolean,
        private val onSelect: (Episode) -> Unit,
    ) : RecyclerView.Adapter<PickerAdapter.Holder>() {

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val number: TextView = view.findViewById(R.id.pickNumber)
            val glyph: android.widget.ImageView = view.findViewById(R.id.pickGlyph)
            val title: TextView = view.findViewById(R.id.pickTitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_episode_pick, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val episode = episodes[position]
            val ctx = holder.itemView.context
            val ordinal = EpisodeAdapter.episodeNumberLabel(episode, position)
            val isCurrent = episode.episodeKey == current?.episodeKey
            val isDownloaded = episode.episodeKey in downloadedKeys
            val title = EpisodeAdapter.episodeTitleLabel(episode)

            holder.number.text = ctx.getString(R.string.episode_card_number, ordinal)
            holder.title.isVisible = titled && title.isNotEmpty()
            holder.title.text = title

            holder.itemView.isSelected = isCurrent
            // 当前集的播放三角优先；已下载且非当前集才显示对勾。
            val showCheck = isDownloaded && !isCurrent
            holder.glyph.isVisible = isCurrent || showCheck
            if (isCurrent || showCheck) {
                holder.glyph.setImageResource(
                    if (isCurrent) R.drawable.ic_episode_current else R.drawable.ic_episode_downloaded,
                )
                holder.glyph.imageTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, if (isCurrent) R.color.accent_text else R.color.text_secondary),
                )
            }
            holder.number.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        isCurrent -> R.color.accent_text
                        isDownloaded -> R.color.text_secondary
                        else -> R.color.text_primary
                    },
                ),
            )
            holder.number.setTypeface(null, if (isCurrent) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            holder.itemView.setBackgroundResource(
                if (isCurrent) R.drawable.bg_episode_card else R.drawable.bg_episode_pick,
            )
            holder.itemView.contentDescription = buildString {
                append(ctx.getString(R.string.episode_card_number, ordinal))
                if (titled && title.isNotEmpty()) append("，").append(title)
                if (isDownloaded) append("，").append(ctx.getString(R.string.download_library_downloaded))
                if (isCurrent) append("，").append(ctx.getString(R.string.download_episode_selected))
            }
            holder.itemView.setOnClickListener { onSelect(episode) }
        }

        override fun getItemCount(): Int = episodes.size
    }
}

/**
 * 选集弹窗的列数与列宽规则。
 *
 * 抽成纯函数是为了能单测：列数算错的表现是「序号贴边」，在真机上很难一眼看出来。
 */
internal object EpisodePickerLayout {
    /** 有标题：两行文字，上限 4 列。 */
    private const val TITLED_MAX_COLUMNS = 4
    /** 只有序号：手机最多 3 列，和预览「手机一屏约 2.5 张、短剧 3 列」一致。 */
    private const val UNTITLED_MAX_COLUMNS_PHONE = 3
    /** 只有序号：平板最多 5 列（用户确认），不与手机共用上限。 */
    private const val UNTITLED_MAX_COLUMNS_TABLET = 5
    /** 与 VideoPlayerActivity.isLargeScreen() 同一标准：600dp 起算平板。 */
    private const val LARGE_SCREEN_MIN_WIDTH_DP = 600
    private const val MIN_COLUMNS = 2
    private const val GAP_DP = 8f
    /** 网格左右内边距：布局写 16dp，格子自身再补 4dp margin，合计与标题行的 20dp 对齐。 */
    private const val PADDING_DP = 16f
    private const val TITLED_MAX_WIDTH_DP = 248f
    private const val UNTITLED_MAX_WIDTH_DP = 148f
    /** 短剧格子里的「第 72 集」加对勾、内边距、边框后的最小可用宽度（dp）。 */
    private const val UNTITLED_MIN_WIDTH_DP = 84f
    /**
     * 窄屏下的列宽下限：手机最多 3 列是设计基线，不能再因为「一格里放不下 84dp」退回 2 列。
     * 320dp 屏扣掉弹窗内边距与列间距后每格约 88dp，用 84dp 判断会失败，用 76dp 才稳。
     * 低于 76dp 时序号真的会贴边，此时才允许退列。
     */
    private const val UNTITLED_MIN_WIDTH_COMPACT_DP = 76f

    /** 有标题的两行卡片：任何宽度都按 4 列封顶，避免一行铺成十几个。 */
    fun titledMaxColumns(): Int = TITLED_MAX_COLUMNS

    /**
     * 只有序号时按设备给列数上限。
     *
     * 之前两种设备共用 8 列：手机上短剧会被排成一屏 8 格，序号贴边、每格窄得不好点。
     * 现在手机收到 3、平板 5，与预览一致；有标题的两行卡片仍按 4 列封顶。
     */
    fun untitledMaxColumns(context: Context): Int {
        val smallestWidthDp = context.resources.configuration.smallestScreenWidthDp
        return if (smallestWidthDp >= LARGE_SCREEN_MIN_WIDTH_DP) {
            UNTITLED_MAX_COLUMNS_TABLET
        } else {
            UNTITLED_MAX_COLUMNS_PHONE
        }
    }

    fun columns(context: Context, titled: Boolean): Int {
        val density = context.resources.displayMetrics.density
        // 弹窗限宽 640dp；取窗口与上限的较小值再减去网格左右的 16dp 内边距。
        // 必须和布局里的 paddingHorizontal 保持一致，否则初始列数会和布局监听算出的不一致、跳一下。
        val windowDp = context.resources.displayMetrics.widthPixels / density
        val widthDp = minOf(windowDp, 640f) - PADDING_DP * 2
        return columnsFor(
            widthPx = (widthDp * density).toInt(),
            titled = titled,
            density = density,
            maxColumns = if (titled) TITLED_MAX_COLUMNS else untitledMaxColumns(context),
        )
    }

    /**
     * 一行卡片的高度（dp）。
     *
     * 无标题：minHeight 52dp 加上下 padding 12dp×2 = 76dp，再加条目 margin 4dp×2 = 86dp。
     * 有标题：第二行 12sp 剧名占 16dp + 3dp 间距 = 19dp，所以 86 + 19 = 105dp。
     * 之前把两者都写成 86dp 是错的——有标题的行会被截掉第二行。
     */
    private const val ROW_HEIGHT_TITLED_DP = 105f
    private const val ROW_HEIGHT_UNTITLED_DP = 86f
    /** 网格上下内边距（dp）。 */
    private const val GRID_PADDING_DP = 20f

    /**
     * 网格需要的高度：行数 × 行高，再夹在 [一行, 可用高度的一半]。
     *
     * 集数少时不留死白，集数多时在网格内部滚动而不是把弹窗顶出屏幕。
     * 抽成纯函数是为了能单测——高度算错的表现是底部被裁，回归时很难发现。
     */
    fun gridHeight(
        density: Float,
        spots: Int,
        columns: Int,
        titled: Boolean,
        availableHeight: Int,
    ): Int {
        if (spots <= 0) return 0
        val rowHeight = (if (titled) ROW_HEIGHT_TITLED_DP else ROW_HEIGHT_UNTITLED_DP) * density
        val padding = GRID_PADDING_DP * density
        val rows = (spots + columns - 1) / columns
        val oneRow = (rowHeight + padding).toInt()
        val desired = (rows * rowHeight + padding).toInt()
        // 上限取可用高度的一半：弹窗还要留出标题、状态行和底部按钮的位置。
        val cap = (availableHeight * 0.5f).toInt().coerceAtLeast(oneRow)
        return desired.coerceIn(oneRow, cap)
    }

    /**
     * 从多到少试列数，取第一个「放得下最窄内容、又不超列宽上限」的方案。
     *
     * 直接用「可用宽 ÷ 最小宽」估算会算多：那只是理论上限，
     * 实际还要减去列间距，否则每列被压窄，文字就顶到边框。
     *
     * 注意上限是「列宽」上限而不是「列数」上限：可用宽度很大时，
     * 若按列宽上限反推会得到比 maxColumns 更多的列，这里必须先被列数夹住，
     * 再退化成「用满 maxColumns、格子留白」——否则超宽窗口会一路退到 2 列。
     */
    fun columnsFor(
        widthPx: Int,
        titled: Boolean,
        density: Float,
        maxColumns: Int = if (titled) TITLED_MAX_COLUMNS else UNTITLED_MAX_COLUMNS_TABLET,
    ): Int {
        if (widthPx <= 0) return MIN_COLUMNS
        val gap = GAP_DP * density
        val minCell = (if (titled) 96f else UNTITLED_MIN_WIDTH_DP) * density
        val compactCell = UNTITLED_MIN_WIDTH_COMPACT_DP * density
        val maxCell = (if (titled) TITLED_MAX_WIDTH_DP else UNTITLED_MAX_WIDTH_DP) * density

        var fallback = MIN_COLUMNS
        for (columns in maxColumns.coerceAtLeast(MIN_COLUMNS) downTo MIN_COLUMNS) {
            val cell = (widthPx - gap * (columns - 1)) / columns
            if (cell >= minCell && cell <= maxCell) return columns
            // 放得下但超上限：说明这个宽度用满列数也不挤，取最大列数
            if (cell > maxCell && columns == maxColumns) fallback = maxColumns
        }
        // 一列都没落在舒适区间时：手机最多 3 列是设计基线，只要每格还不至于贴边（compactCell），
        // 就按设备上限排，而不是静默退到 2 列——那会让「短剧 3 列」在窄屏上直接失效。
        // 有标题的两行卡片不适用：标题会折行，4 列在窄屏上确实放不下。
        if (!titled && maxColumns > MIN_COLUMNS) {
            val widest = (widthPx - gap * (maxColumns - 1)) / maxColumns
            if (widest >= compactCell) return maxColumns
        }
        return fallback
    }
}
