package com.aiyifan.app.feature.download

import android.text.SpannableString
import android.text.Spanned
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.model.EpisodeTitles
import com.aiyifan.app.databinding.ItemDownloadCollectionEpisodeBinding

private val bangumiDecimalOrdinal = Regex("""\d+\.\d+""")

internal data class DownloadCollectionRow(
    val download: LibraryDownload,
    val watchPercent: Int?,
    val editing: Boolean,
    val selected: Boolean,
    val removing: Boolean,
)

internal class DownloadCollectionAdapter(
    private val click: (String) -> Unit,
    private val longPress: (String) -> Boolean,
) : ListAdapter<DownloadCollectionRow, DownloadCollectionAdapter.Holder>(object : DiffUtil.ItemCallback<DownloadCollectionRow>() {
    override fun areItemsTheSame(old: DownloadCollectionRow, new: DownloadCollectionRow) = old.download.id == new.download.id
    override fun areContentsTheSame(old: DownloadCollectionRow, new: DownloadCollectionRow) = old == new
}) {
    class Holder(val binding: ItemDownloadCollectionEpisodeBinding) : RecyclerView.ViewHolder(binding.root)

    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemDownloadCollectionEpisodeBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        val item = row.download
        with(holder.binding) {
            val context = root.context
            val rawTitle = item.episode.episodeTitle
            val decimal = rawTitle.substringBefore(" · ").trim().takeIf(bangumiDecimalOrdinal::matches)
            val number = decimal ?: EpisodeTitles.number(rawTitle, item.order)?.trimStart('0')?.ifEmpty { "0" }
            val episodeLabel = number?.let { context.getString(R.string.episode_card_number, it) }
            val name = if (decimal != null) rawTitle.substringAfter(" · ", "")
                else EpisodeTitles.title(rawTitle).ifBlank { rawTitle.takeIf { EpisodeTitles.number(it) == null }.orEmpty() }
            episodeTitle.text = listOfNotNull(episodeLabel, name.takeIf(String::isNotBlank)).joinToString(" · ")
            val size = Formatter.formatShortFileSize(context, item.bytes.coerceAtLeast(0))
            val progress = row.watchPercent?.let { context.getString(R.string.download_library_watched_percent, it) }
            episodeMeta.text = when {
                row.removing -> context.getString(R.string.download_removing)
                progress != null -> SpannableString("$progress · $size").apply {
                    setSpan(ForegroundColorSpan(context.getColor(R.color.accent_text)), 0, progress.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> size
            }
            selection.isVisible = row.editing
            selection.isChecked = row.selected
            playIcon.isVisible = !row.editing && !row.removing
            root.contentDescription = "${episodeTitle.text}，${episodeMeta.text}"
            root.setOnClickListener { click(item.id) }
            root.setOnLongClickListener { longPress(item.id) }
            root.isEnabled = !row.removing
            root.isLongClickable = !row.editing && !row.removing
            ViewCompat.setAccessibilityDelegate(root, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    if (row.editing) {
                        info.className = "android.widget.CheckBox"
                        info.isCheckable = true
                        info.isChecked = row.selected
                    }
                }
            })
            ViewCompat.replaceAccessibilityAction(root, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                if (root.isLongClickable) context.getString(R.string.download_library_manage_title) else null, null)
        }
    }
}
