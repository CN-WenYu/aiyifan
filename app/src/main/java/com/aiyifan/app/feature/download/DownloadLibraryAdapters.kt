package com.aiyifan.app.feature.download

import android.content.Context
import android.text.format.Formatter
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.databinding.ItemDownloadBinding
import com.aiyifan.app.databinding.ItemDownloadEpisodeBinding
import com.aiyifan.app.databinding.ItemDownloadFilmBinding
import com.aiyifan.app.core.ui.clipToRoundedOutline
import com.bumptech.glide.Glide
import java.io.File

internal data class DownloadRow(
    val id: String, val title: String, val subtitle: String, val status: String,
    val statusColor: Int, val size: String, val percent: Int?, val action: Int,
    val enabled: Boolean, val canDelete: Boolean, val poster: File?, val editing: Boolean, val selected: Boolean,
)

internal class DownloadAdapter(private val click: (String) -> Unit, private val longPress: (String) -> Unit) :
    ListAdapter<DownloadRow, DownloadAdapter.Holder>(object : DiffUtil.ItemCallback<DownloadRow>() {
        override fun areItemsTheSame(oldItem: DownloadRow, newItem: DownloadRow) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: DownloadRow, newItem: DownloadRow) = oldItem == newItem
    }) {
    class Holder(val binding: ItemDownloadBinding) : RecyclerView.ViewHolder(binding.root)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDownloadBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        // 圆角海报靠代码裁剪：XML 的 android:clipToOutline 在 minSdk 24 上不生效
        binding.poster.clipToRoundedOutline()
        return Holder(binding)
    }
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        with(holder.binding) {
            title.text = row.title
            subtitle.text = row.subtitle
            subtitle.isVisible = row.subtitle.isNotBlank()
            separator.isVisible = subtitle.isVisible
            status.text = row.status
            status.setTextColor(root.context.getColor(row.statusColor))
            size.text = row.size
            size.isVisible = row.size.isNotEmpty()
            progress.isVisible = row.percent != null
            row.percent?.let { progress.setProgressCompat(it, false) }
            selection.isVisible = row.editing
            selection.isChecked = row.selected
            root.isSelected = row.editing && row.selected
            root.setOnClickListener { click(row.id) }
            root.isClickable = if (row.editing) row.canDelete else row.enabled
            root.setOnLongClickListener { longPress(row.id); true }
            root.isLongClickable = row.canDelete
            ViewCompat.replaceAccessibilityAction(root, AccessibilityActionCompat.ACTION_CLICK,
                if (!row.editing && row.enabled) root.context.getString(row.action) else null, null)
            poster.loadLocalPoster(row.poster)
        }
    }
}

internal data class DownloadFilmRow(val film: DownloadFilm, val poster: File?, val editing: Boolean, val selected: Boolean)

internal class DownloadFilmAdapter(
    private val play: (String) -> Unit,
    private val click: (String) -> Unit,
    private val longPress: (String) -> Unit,
) : ListAdapter<DownloadFilmRow, DownloadFilmAdapter.Holder>(object : DiffUtil.ItemCallback<DownloadFilmRow>() {
    override fun areItemsTheSame(oldItem: DownloadFilmRow, newItem: DownloadFilmRow) = oldItem.film.detail.mediaKey == newItem.film.detail.mediaKey
    override fun areContentsTheSame(oldItem: DownloadFilmRow, newItem: DownloadFilmRow) = oldItem == newItem
}) {
    class Holder(val binding: ItemDownloadFilmBinding) : RecyclerView.ViewHolder(binding.root)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDownloadFilmBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.poster.clipToRoundedOutline()
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        val film = row.film
        val context = holder.itemView.context
        with(holder.binding) {
            title.text = film.detail.title
            meta.text = listOfNotNull(film.detail.typeName, film.detail.publishTime, film.detail.updateMsg)
                .filter { it.isNotBlank() }.joinToString(" · ")
            meta.isVisible = meta.text.isNotEmpty()
            summary.text = context.getString(R.string.download_library_summary, film.completed.size, Formatter.formatShortFileSize(context, film.totalBytes))
            poster.loadLocalPoster(row.poster)
            selection.isVisible = row.editing
            selection.isChecked = row.selected
            root.isSelected = row.selected
            root.setOnClickListener { click(film.detail.mediaKey) }
            root.setOnLongClickListener { longPress(film.detail.mediaKey); true }
            playButton.isVisible = !row.editing
            playButton.setOnLongClickListener { longPress(film.detail.mediaKey); true }
            playButton.contentDescription = context.getString(R.string.download_play_film, film.detail.title)
            playButton.setOnClickListener { play(film.detail.mediaKey) }
        }
    }
}

internal fun bindLibraryEpisode(
    binding: ItemDownloadEpisodeBinding,
    episode: LibraryEpisode,
    managing: Boolean,
    selected: Boolean,
    removing: Boolean,
    click: () -> Unit,
    longPress: () -> Boolean,
) {
    val context = binding.root.context
    val available = episode.state == LibraryEpisodeState.DOWNLOADED
    val clickable = !removing && (available || !managing && episode.state == LibraryEpisodeState.NOT_DOWNLOADED)
    val longClickable = available && !removing && !managing
    val state = if (removing) LibraryEpisodeState.DOWNLOADED else episode.state
    val watchPercent = episode.watchPercent?.takeIf { state == LibraryEpisodeState.DOWNLOADED }
    binding.episodeTitle.text = episode.episode.episodeTitle
    val accessibleState = listOfNotNull(
        episode.episode.episodeTitle,
        watchPercent?.let { context.getString(R.string.download_library_watched_percent, it) },
        context.getString(state.label()),
    ).joinToString("，")
    binding.episodeTitle.contentDescription = accessibleState
    binding.episodeState.isVisible = true
    binding.episodeState.text = watchPercent?.let { context.getString(R.string.download_library_watched_percent, it) }
        ?: context.getString(state.label())
    binding.episodeState.setTextColor(
        context.getColor(if (state == LibraryEpisodeState.DOWNLOADED) R.color.accent else R.color.text_secondary),
    )
    // MaterialCardView ignores checked changes while disabled or not checkable.
    binding.root.isEnabled = true
    binding.root.isCheckable = true
    binding.root.isChecked = selected
    binding.root.isCheckable = managing && clickable
    binding.root.strokeWidth = context.dp(if (selected) 2 else 1)
    binding.root.setStrokeColor(context.getColor(if (selected) R.color.accent else R.color.outline))
    binding.root.setCardBackgroundColor(context.getColor(if (selected) R.color.chip_selected else R.color.field_bg))
    binding.root.contentDescription = accessibleState
    binding.root.setOnClickListener { click() }
    binding.root.setOnLongClickListener { longPress() }
    binding.root.isEnabled = clickable
    binding.root.isClickable = clickable
    binding.root.isLongClickable = longClickable
    binding.root.isFocusable = true
    ViewCompat.replaceAccessibilityAction(binding.root, AccessibilityActionCompat.ACTION_LONG_CLICK,
        if (longClickable) context.getString(R.string.download_library_manage_title) else null, null)
}

internal fun LibraryEpisodeState.label(): Int = when (this) {
    LibraryEpisodeState.DOWNLOADED -> R.string.download_library_downloaded
    LibraryEpisodeState.NOT_DOWNLOADED -> R.string.download_library_not_downloaded
    LibraryEpisodeState.DOWNLOADING -> R.string.download_running
    LibraryEpisodeState.WAITING_WIFI -> R.string.download_waiting_wifi
    LibraryEpisodeState.WAITING_NETWORK -> R.string.download_waiting_network
    LibraryEpisodeState.QUEUED -> R.string.download_queued
    LibraryEpisodeState.PAUSED -> R.string.download_paused
    LibraryEpisodeState.FAILED -> R.string.download_failed
    LibraryEpisodeState.REMOVING -> R.string.download_removing
    LibraryEpisodeState.PREPARING -> R.string.download_library_preparing
}

private fun ImageView.loadLocalPoster(file: File?) {
    Glide.with(this).load(file).placeholder(R.drawable.bg_poster).error(R.drawable.bg_poster).into(this)
}

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
