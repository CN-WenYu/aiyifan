package com.aiyifan.app.feature.download

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.ui.ChipAppearanceResolver
import com.aiyifan.app.core.ui.EpisodeAdapter
import com.aiyifan.app.databinding.ItemDownloadEpisodeBinding
import com.aiyifan.app.databinding.ItemDownloadEpisodeRowBinding

/**
 * 下载弹窗的选集列表：有真实剧名用单列，只有序号用网格。
 *
 * 与详情页共用同一套条目布局与标签解析（[EpisodeAdapter]），区别只在勾选状态：
 * 详情页是「点一下就播放」，这里是「点一下切换选中」。
 */
internal class EpisodeGridAdapter(
    private val episodes: List<Episode>,
    private val toggle: (String) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private data class Row(val checked: Boolean, val existingStatus: Int?, val enabled: Boolean)
    private var rows = episodes.map { Row(false, null, false) }

    /** 有真实剧名时弹窗也用单列，与详情页同一套规则。 */
    fun setTitled(hasTitles: Boolean) {
        if (titled == hasTitles) return
        titled = hasTitles
        notifyItemRangeChanged(0, itemCount)
    }

    private var titled = false

    private companion object {
        /** 已下载行整体压暗，与可选行拉开差距；仍保持可读。 */
        const val DOWNLOADED_ALPHA = 0.55f
        const val TYPE_CELL = 0
        const val TYPE_ROW = 1
    }

    fun submitState(selected: Set<String>, existing: Map<String, Int>, loaded: Boolean) {
        val updated = episodes.map { episode ->
            Row(episode.episodeKey in selected && episode.episodeKey !in existing,
                existing[episode.episodeKey], loaded && episode.episodeKey !in existing)
        }
        val previous = rows
        rows = updated
        updated.indices.filter { previous[it] != updated[it] }.forEach { notifyItemChanged(it) }
    }

    override fun getItemViewType(position: Int): Int = if (titled) TYPE_ROW else TYPE_CELL

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_ROW) {
            RowHolder(ItemDownloadEpisodeRowBinding.inflate(inflater, parent, false).root, toggle)
        } else {
            CellHolder(ItemDownloadEpisodeBinding.inflate(inflater, parent, false), toggle)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val episode = episodes[position]
        val row = rows[position]
        when (holder) {
            is RowHolder -> holder.bind(
                episode = episode,
                position = position,
                checked = row.checked,
                enabled = row.enabled,
                downloaded = row.existingStatus != null,
            )
            is CellHolder -> holder.bind(
                episode = episode,
                position = position,
                checked = row.checked,
                enabled = row.enabled,
                downloaded = row.existingStatus != null,
            )
        }
    }

    override fun getItemCount() = episodes.size

    /** 单列条目：标题独占宽度，集号与状态退为辅助信息。 */
    class RowHolder(
        root: ViewGroup,
        private val toggle: (String) -> Unit,
    ) : RecyclerView.ViewHolder(root) {
        private val binding = ItemDownloadEpisodeRowBinding.bind(root)
        fun bind(episode: Episode, position: Int, checked: Boolean, enabled: Boolean, downloaded: Boolean) {
            val context = binding.root.context
            binding.root.isEnabled = enabled
            binding.checkBox.isVisible = !downloaded
            binding.checkMark.isVisible = checked && !downloaded
            binding.downloadedMark.isVisible = downloaded
            binding.downloadedTag.isVisible = downloaded
            binding.checkBox.setBackgroundResource(
                if (checked) R.drawable.bg_download_checkbox_checked else R.drawable.bg_download_checkbox,
            )
            binding.root.setCardBackgroundColor(
                ContextCompat.getColor(
                    context,
                    if (checked && !downloaded) R.color.chip_selected else R.color.field_bg,
                ),
            )
            binding.root.strokeColor = ContextCompat.getColor(
                context,
                if (checked && !downloaded) R.color.accent else R.color.outline,
            )
            // Name the state for screen readers; sighted users read it from the shapes above.
            binding.root.contentDescription = "${episode.episodeTitle}，${context.getString(
                when {
                    downloaded -> R.string.download_library_downloaded
                    checked -> R.string.download_episode_selected
                    else -> R.string.download_episode_available
                },
            )}"
            // 单列条目的集号列在布局里默认隐藏（网格形态不用它），这里要显式打开。
            binding.episodeNumber.isVisible = true
            binding.episodeNumber.text = EpisodeAdapter.episodeNumberLabel(episode, position)
            binding.episodeTitle.text = EpisodeAdapter.episodeTitleLabel(episode)
            val ink = ContextCompat.getColor(
                context,
                if (downloaded) R.color.text_secondary else R.color.text_primary,
            )
            binding.episodeNumber.setTextColor(
                ContextCompat.getColor(context, if (downloaded) R.color.text_secondary else R.color.accent_text),
            )
            binding.episodeTitle.setTextColor(ink)
            binding.root.alpha = if (downloaded) DOWNLOADED_ALPHA else 1f
            binding.root.setOnClickListener {
                if (enabled) toggle(episode.episodeKey)
            }
        }
    }

    /** 网格条目：只有序号。已下载不显示可勾选方框，避免被误读成「还没选」。 */
    class CellHolder(
        private val binding: ItemDownloadEpisodeBinding,
        private val toggle: (String) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(episode: Episode, position: Int, checked: Boolean, enabled: Boolean, downloaded: Boolean) {
            val appearance = ChipAppearanceResolver.forSelection(checked)
            binding.episodeTitle.text = EpisodeAdapter.cellLabel(episode, position)
            binding.episodeTitle.isSelected = checked
            binding.root.isSelected = checked
            binding.root.setBackgroundResource(appearance.backgroundRes)
            binding.episodeTitle.setTextColor(binding.root.resources.getColor(appearance.textColorRes, null))
            // 网格单元没有独立的状态行：已下载靠勾形角标 + 降透明度表达。
            // 这一层不渲染任何文本，序号才是唯一的内容。
            binding.root.alpha = if (downloaded) DOWNLOADED_ALPHA else 1f
            binding.root.isEnabled = enabled
            binding.root.contentDescription = buildString {
                append(episode.episodeTitle)
                if (downloaded) append("，").append(
                    binding.root.context.getString(R.string.download_library_downloaded),
                )
            }
            binding.root.setOnClickListener {
                if (enabled) toggle(episode.episodeKey)
            }
        }
    }
}
