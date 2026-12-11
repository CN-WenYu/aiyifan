package com.aiyifan.app.core.ui

import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.R
import com.aiyifan.app.core.model.SearchSuggestion
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.databinding.ItemSearchResultBinding
import com.aiyifan.app.databinding.ItemSearchSuggestionBinding
import com.bumptech.glide.Glide

class SearchSuggestionAdapter(
    private val onClick: (SearchSuggestion) -> Unit,
) : RecyclerView.Adapter<SearchSuggestionAdapter.SuggestionViewHolder>() {
    private var items = emptyList<SearchSuggestion>()

    fun submitList(suggestions: List<SearchSuggestion>) {
        val updated = suggestions.toList()
        val diff = calculateListDiff(items, updated, sameItem = { old, new -> old.keyword == new.keyword })
        items = updated
        diff.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SuggestionViewHolder =
        SuggestionViewHolder(ItemSearchSuggestionBinding.inflate(LayoutInflater.from(parent.context), parent, false), onClick)

    override fun onBindViewHolder(holder: SuggestionViewHolder, position: Int) = holder.bind(items[position])

    override fun getItemCount(): Int = items.size

    class SuggestionViewHolder(
        private val binding: ItemSearchSuggestionBinding,
        private val onClick: (SearchSuggestion) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SearchSuggestion) {
            binding.suggestionText.text = item.keyword
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

class SearchResultAdapter(
    private val anime: Boolean,
    private val onClick: (VideoSummary) -> Unit,
    private val onPlayClick: (VideoSummary) -> Unit,
) : RecyclerView.Adapter<SearchResultAdapter.ResultViewHolder>() {
    private var items = emptyList<VideoSummary>()
    private val details = mutableMapOf<String, VideoDetail>()

    fun submitList(results: List<VideoSummary>) {
        val updated = results.toList()
        val diff = calculateListDiff(items, updated, sameItem = { old, new -> old.mediaKey == new.mediaKey }) { old, new ->
            items[old] == updated[new] && items[old].mediaKey !in details
        }
        items = updated
        details.clear()
        diff.dispatchUpdatesTo(this)
    }

    fun detailKeysInRange(first: Int, last: Int): List<String> {
        if (first !in items.indices || last !in items.indices || first > last) return emptyList()
        return items.subList(first, last + 1)
            .filter { anime || it.episodePreviews.isNotEmpty() }
            .map(VideoSummary::mediaKey)
    }

    fun updateDetails(detail: VideoDetail) {
        details[detail.mediaKey] = detail
        items.forEachIndexed { index, item ->
            if (item.mediaKey == detail.mediaKey) notifyItemChanged(index, detail)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ResultViewHolder {
        val binding = ItemSearchResultBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.poster.clipToRoundedOutline()
        return ResultViewHolder(binding, onClick, onPlayClick)
    }

    override fun onBindViewHolder(holder: ResultViewHolder, position: Int) {
        val item = items[position]
        holder.bind(item, details[item.mediaKey])
    }

    override fun onBindViewHolder(holder: ResultViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads)
            return
        }
        val item = items[position]
        holder.bindDetails(item, SearchResultPresentation.from(item, details[item.mediaKey]))
    }

    override fun getItemCount(): Int = items.size

    class ResultViewHolder(
        private val binding: ItemSearchResultBinding,
        private val onClick: (VideoSummary) -> Unit,
        private val onPlayClick: (VideoSummary) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        private var boundMediaKey: String? = null

        fun bind(item: VideoSummary, detail: VideoDetail?) {
            if (boundMediaKey != item.mediaKey) binding.episodePreviewScroll.scrollTo(0, 0)
            boundMediaKey = item.mediaKey
            val presentation = SearchResultPresentation.from(item, detail)

            binding.title.text = item.title
            binding.primaryMeta.setOptionalText(presentation.primaryMeta)
            binding.secondaryMeta.setOptionalText(presentation.secondaryMeta)
            binding.credits.setOptionalText(presentation.credits)
            bindDetails(item, presentation)
            if (item.coverUrl.isBlank()) {
                binding.poster.setImageDrawable(null)
            } else {
                Glide.with(binding.poster)
                    .load(item.coverUrl)
                    .centerCrop()
                    .into(binding.poster)
            }
            binding.root.setOnClickListener { onClick(item) }
            binding.playButton.setOnClickListener { onPlayClick(item) }
            binding.viewAllButton.setOnClickListener { onClick(item) }
        }

        fun bindDetails(item: VideoSummary, presentation: SearchResultPresentation) {
            val countText = presentation.episodeCount?.let {
                binding.root.context.getString(R.string.video_episode_total, it)
            }
            binding.searchEpisodeTotal.setOptionalText(countText.orEmpty())
            binding.episodePreviewRow.isVisible = presentation.showEpisodePreviews
            binding.episodePreviewContainer.removeAllViews()
            presentation.episodeLabels.forEach { label ->
                binding.episodePreviewContainer.addView(
                    TextView(binding.root.context).apply {
                        text = label
                        gravity = Gravity.CENTER
                        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                        textSize = 12f
                        setBackgroundResource(R.drawable.bg_episode_preview)
                        setOnClickListener { onClick(item) }
                    },
                    LinearLayout.LayoutParams(dpToPx(40), dpToPx(32)).apply {
                        marginEnd = dpToPx(6)
                    },
                )
            }
        }

        private fun TextView.setOptionalText(value: String) {
            isVisible = value.isNotBlank()
            text = value
        }

        private fun dpToPx(value: Int): Int =
            (value * binding.root.resources.displayMetrics.density).toInt()
    }
}
