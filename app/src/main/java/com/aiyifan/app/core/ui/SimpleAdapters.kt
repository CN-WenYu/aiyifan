package com.aiyifan.app.core.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.model.Comment
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.EpisodeTitles
import com.aiyifan.app.databinding.ItemCommentBinding
import com.aiyifan.app.databinding.ItemEpisodeBinding
import com.aiyifan.app.databinding.ItemEpisodeRowBinding

/**
 * 选集适配器。
 *
 * 上游给不给剧集标题决定了该用哪种形态：番剧（Bangumi 源）的 episodeTitle 形如
 * 「1 · 初次相遇」，用单列把宽度全给标题；影视与短剧只有「01」「02」，用紧凑网格。
 * 调用方负责按 [com.aiyifan.app.core.model.VideoDetail.hasTitledEpisodes] 切换
 * LayoutManager，适配器只按 [setTitled] 决定绑哪种条目。
 */
class EpisodeAdapter(
    private val onClick: (Episode) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val items = mutableListOf<Episode>()
    private var selectedKey: String? = null
    private var selectionEnabled = true
    private var downloadedKeys: Set<String>? = null
    private var titled = false

    /** 有真实剧集标题时用单列条目，否则用序号网格条目。 */
    fun setTitled(hasTitles: Boolean) {
        if (titled == hasTitles) return
        titled = hasTitles
        notifyDataSetChanged()
    }

    fun submitList(
        episodes: List<Episode>,
        selected: Episode?,
        enabled: Boolean = true,
        downloadedEpisodeKeys: Set<String>? = null,
    ) {
        if (items == episodes && selectedKey == selected?.episodeKey && selectionEnabled == enabled && downloadedKeys == downloadedEpisodeKeys) return
        items.clear()
        items.addAll(episodes)
        selectedKey = selected?.episodeKey
        selectionEnabled = enabled
        downloadedKeys = downloadedEpisodeKeys
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int = if (titled) TYPE_ROW else TYPE_CELL

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_ROW) {
            RowHolder(ItemEpisodeRowBinding.inflate(inflater, parent, false), onClick)
        } else {
            CellHolder(ItemEpisodeBinding.inflate(inflater, parent, false), onClick)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val episode = items[position]
        val selected = episode.episodeKey == selectedKey
        val downloaded = downloadedKeys?.contains(episode.episodeKey)
        when (holder) {
            is RowHolder -> holder.bind(episode, position, selected, selectionEnabled, downloaded)
            is CellHolder -> holder.bind(episode, position, selected, selectionEnabled, downloaded)
        }
    }

    override fun getItemCount(): Int = items.size

    /** 单列条目：标题是这一行存在的原因，集号与状态退为辅助信息。 */
    class RowHolder(
        private val binding: ItemEpisodeRowBinding,
        private val onClick: (Episode) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(episode: Episode, position: Int, selected: Boolean, enabled: Boolean, downloaded: Boolean?) {
            binding.episodeNumber.text = episodeNumberLabel(episode, position)
            binding.episodeTitle.text = episodeTitleLabel(episode)
            binding.episodeState.isVisible = downloaded != null
            binding.episodeState.setText(
                if (downloaded == true) R.string.download_library_downloaded
                else R.string.download_library_not_downloaded,
            )
            binding.rowSelected.isVisible = selected
            binding.root.isSelected = selected
            binding.root.alpha = if (enabled) 1f else DISABLED_ALPHA
            binding.root.isEnabled = enabled
            binding.root.setOnClickListener { onClick(episode) }
        }
    }

    /** 网格条目：只有序号，状态靠底色与角标表达。 */
    class CellHolder(
        private val binding: ItemEpisodeBinding,
        private val onClick: (Episode) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(episode: Episode, position: Int, selected: Boolean, enabled: Boolean, downloaded: Boolean?) {
            val appearance = ChipAppearanceResolver.forSelection(selected)
            binding.episodeTitle.text = cellLabel(episode, position)
            binding.episodeTitle.isSelected = selected
            binding.root.isSelected = selected
            binding.root.setBackgroundResource(appearance.backgroundRes)
            binding.episodeTitle.setTextColor(binding.root.resources.getColor(appearance.textColorRes, null))
            binding.episodeDownloaded.isVisible = downloaded == true && !selected
            binding.episodeState.isVisible = false
            binding.root.alpha = if (enabled) 1f else DISABLED_ALPHA
            binding.root.isEnabled = enabled
            binding.root.contentDescription = buildString {
                append(episode.episodeTitle)
                if (downloaded == true) append("，").append(
                    binding.root.context.getString(R.string.download_library_downloaded),
                )
            }
            binding.root.setOnClickListener { onClick(episode) }
        }
    }

    companion object {
        private const val TYPE_ROW = 0
        private const val TYPE_CELL = 1
        private const val DISABLED_ALPHA = 0.45f

        /** 「第 1 集 初次相遇」→ 集号列显示 01；标题里没有集号时用条目位置。 */
        internal fun episodeNumberLabel(episode: Episode, position: Int? = null): String =
            EpisodeTitles.number(episode.episodeTitle, position) ?: PLACEHOLDER_ORDINAL

        /**
         * 单列里标题去掉开头的集号，避免与左侧集号列重复。
         *
         * 上游只有序号时（如「01」），剥完是空串——这里必须返回空串，
         * 不能回落成原文，否则标题列会再显示一次「01」，和集号列重复。
         */
        internal fun episodeTitleLabel(episode: Episode): String =
            EpisodeTitles.title(episode.episodeTitle)

        /** 网格里只放序号；没有集号时用条目位置，绝不拿记录 ID 兜底。 */
        internal fun cellLabel(episode: Episode, position: Int? = null): String =
            EpisodeTitles.cellLabel(episode.episodeTitle, position)

        private const val PLACEHOLDER_ORDINAL = "—"
    }
}

class CommentAdapter : RecyclerView.Adapter<CommentAdapter.CommentViewHolder>() {
    private val items = mutableListOf<Comment>()

    fun submitList(comments: List<Comment>) {
        items.clear()
        items.addAll(comments)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CommentViewHolder {
        val binding = ItemCommentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return CommentViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CommentViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class CommentViewHolder(
        private val binding: ItemCommentBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(comment: Comment) {
            binding.user.text = "${comment.userName} · ${comment.postTime}"
            binding.content.text = "${comment.content}  赞 ${comment.likeCount}"
        }
    }
}