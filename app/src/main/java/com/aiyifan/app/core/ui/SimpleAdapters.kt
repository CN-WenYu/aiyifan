package com.aiyifan.app.core.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.model.Comment
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.EpisodeTitles
import com.aiyifan.app.databinding.ItemCommentBinding
import com.aiyifan.app.databinding.ItemEpisodeCardBinding

/**
 * 选集轨适配器（横向滚动）。
 *
 * 卡片两行：上行「第 N 集」+ 状态图标，下行剧名。宽度随内容自适应，
 * 由布局的 minWidth / maxWidth 夹住（见 item_episode_card.xml）。
 *
 * 形态不再按内容分叉：番剧与影视/短剧共用同一种卡片，区别只是有没有第二行。
 * 有真实剧名时卡片自然变宽，只有序号时收到最小宽——这比维护两套
 * 完全不同的布局（单列列表 / 网格）更不容易出错。
 */
class EpisodeAdapter(
    private val onClick: (Episode) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val items = mutableListOf<Episode>()
    private var selectedKey: String? = null
    private var downloadedKeys: Set<String>? = null
    private var titled = false
    private var selectionEnabled = true

    fun setSelectionEnabled(enabled: Boolean) {
        if (selectionEnabled == enabled) return
        selectionEnabled = enabled
        notifyItemRangeChanged(0, itemCount, SelectionEnabledChanged)
    }

    /** 有真实剧集标题时卡片显示第二行；否则只显示集号。 */
    fun setTitled(hasTitles: Boolean) {
        if (titled == hasTitles) return
        titled = hasTitles
        notifyDataSetChanged()
    }

    fun submitList(
        episodes: List<Episode>,
        selected: Episode?,
        downloadedEpisodeKeys: Set<String>? = null,
    ) {
        val newKey = selected?.episodeKey
        val previousKey = selectedKey
        val previousDownloaded = downloadedKeys
        selectedKey = newKey
        downloadedKeys = downloadedEpisodeKeys
        if (items != episodes) {
            items.clear()
            items.addAll(episodes)
            notifyDataSetChanged()
        } else if (previousKey != newKey || previousDownloaded != downloadedKeys) {
            items.forEachIndexed { index, episode ->
                val key = episode.episodeKey
                if ((key == previousKey) != (key == newKey) ||
                    previousDownloaded?.contains(key) != downloadedKeys?.contains(key)
                ) notifyItemChanged(index)
            }
        }
    }

    /** 当前集在列表中的位置；用于把轨道滚到正中。 */
    fun selectedPosition(): Int = items.indexOfFirst { it.episodeKey == selectedKey }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return CardHolder(ItemEpisodeCardBinding.inflate(inflater, parent, false)) { episode ->
            if (selectionEnabled) onClick(episode)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val episode = items[position]
        val selected = episode.episodeKey == selectedKey
        val downloaded = downloadedKeys?.contains(episode.episodeKey)
        (holder as CardHolder).bind(episode, position, selected, downloaded, titled)
        holder.itemView.isEnabled = selectionEnabled
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it === SelectionEnabledChanged }) {
            holder.itemView.isEnabled = selectionEnabled
        } else {
            onBindViewHolder(holder, position)
        }
    }

    override fun getItemCount(): Int = items.size

    /**
     * 轨道卡片。
     *
     * 状态同时用形状和颜色表达：当前集换强调色描边 + 播放三角，
     * 已下载换对勾 + 降为次要色。只靠颜色的话，色弱与深色模式下分不出来。
     */
    class CardHolder(
        private val binding: ItemEpisodeCardBinding,
        private val onClick: (Episode) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(
            episode: Episode,
            position: Int,
            selected: Boolean,
            downloaded: Boolean?,
            titled: Boolean,
        ) {
            val ctx = binding.root.context
            val numberLabel = cardNumberLabel(episode, position)
            binding.episodeNumber.text = numberLabel

            val title = episodeTitleLabel(episode)
            val showTitle = titled && title.isNotEmpty()
            binding.episodeTitle.isVisible = showTitle
            binding.episodeTitle.text = title

            binding.root.isSelected = selected
            // 已下载且不是当前集时才显示对勾：当前集的播放三角优先，两个图标会打架。
            val showCheck = downloaded == true && !selected
            binding.episodeGlyph.isVisible = selected || showCheck
            if (selected || showCheck) {
                binding.episodeGlyph.setImageResource(
                    if (selected) R.drawable.ic_episode_current else R.drawable.ic_episode_downloaded,
                )
                binding.episodeGlyph.imageTintList = ColorStateList.valueOf(
                    ctx.getColor(if (selected) R.color.accent_text else R.color.text_secondary),
                )
            }
            binding.episodeNumber.setTextColor(
                ctx.getColor(
                    when {
                        selected -> R.color.accent_text
                        downloaded == true -> R.color.text_secondary
                        else -> R.color.text_primary
                    },
                ),
            )
            // 当前集的集号加粗；setTypeface 比 fake bold 位运算更可控
            binding.episodeNumber.setTypeface(
                null,
                if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL,
            )

            binding.root.contentDescription = buildString {
                append(numberLabel)
                if (showTitle) append("，").append(title)
                if (showCheck) append("，").append(ctx.getString(R.string.download_library_downloaded))
                if (selected) append("，").append(ctx.getString(R.string.download_episode_selected))
            }
            binding.root.setOnClickListener { onClick(episode) }
        }
    }

    private object SelectionEnabledChanged

    companion object {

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

        /** 卡片上行的完整文案：「第 12 集」；占位符原样返回。 */
        internal fun cardNumberLabel(episode: Episode, position: Int? = null): String {
            val ordinal = episodeNumberLabel(episode, position)
            return if (ordinal == PLACEHOLDER_ORDINAL) ordinal else "第 $ordinal 集"
        }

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
