package com.aiyifan.app.feature.navigation

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.BuildConfig
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.ShortDramaDiscovery
import com.aiyifan.app.core.data.anime.AnimeBrowseQuery
import com.aiyifan.app.core.data.anime.AnimeBrowseSort
import com.aiyifan.app.core.data.remote.NavigationChannel
import com.aiyifan.app.core.data.remote.ChannelSort
import com.aiyifan.app.core.data.remote.NavigationTag
import com.aiyifan.app.core.data.remote.SHORT_DRAMA_CHANNEL_ID
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.core.ui.VideoPosterAdapter
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.catalogChip
import com.aiyifan.app.core.ui.createOptionsSheet
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.databinding.ActivityNavigationResultsBinding
import com.aiyifan.app.databinding.ItemCatalogResultActionBinding
import com.aiyifan.app.feature.startup.StartupActivity
import com.aiyifan.app.feature.video.VideoPlayerActivity
import com.bumptech.glide.Glide
import java.util.Calendar
import com.aiyifan.app.core.ui.ContentStatusKind
import com.aiyifan.app.core.ui.renderContentStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class NavigationResultsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityNavigationResultsBinding
    private lateinit var adapter: VideoPosterAdapter
    private val repository get() = AppGraph.channelNavigationRepository
    private val videos = linkedMapOf<String, VideoSummary>()
    private var page = 1
    private var hasMore = true
    private var failed = false
    private var loadJob: Job? = null
    private var animeQuery = AnimeBrowseQuery()
    private var channelSort = ChannelSort.DEFAULT
    private val anime by lazy { BuildConfig.ANIME_ENABLED && intent.getBooleanExtra("anime", false) }
    private var channelId = ""
    private var channelName = ""
    private var channels = emptyList<NavigationChannel>()
    private var openWithAll = false
    private var filters = VideoFilters()
    private var channelTags = emptyList<NavigationTag>()
    private val regions = sortedSetOf<String>()
    private val languages = sortedSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        if (StartupSession.mode != AppMode.ONLINE) {
            super.onCreate(null)
            StartupActivity.restart(this)
            return
        }
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()
        binding = ActivityNavigationResultsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarsPadding(left = true, right = true, bottom = true)
        binding.topBar.applySystemBarsPadding(top = true, growHeight = true)
        binding.backButton.setOnClickListener { finish() }
        listOf(binding.sortAction.root, binding.filterAction.root).forEach { action ->
            ViewCompat.setAccessibilityDelegate(action, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            })
        }
        binding.resultSkeletonGrid.showSkeletonGrid(extraRowHeight = resources.getDimensionPixelSize(R.dimen.dp_34))

        val initialTag = NavigationTag(intent.getStringExtra("tagId").orEmpty(), intent.getStringExtra("tagName").orEmpty(),
            intent.getIntExtra("classType", 1), intent.getIntExtra("index", 1), intent.getStringExtra("subId").orEmpty())
        if (anime) {
            animeQuery = AnimeBrowseQuery(
                year = savedInstanceState?.getInt("year")?.takeIf { it > 0 },
                season = savedInstanceState?.getInt("season")?.takeIf { it in 1..4 },
                minimumScore = savedInstanceState?.getInt("minimumScore")?.takeIf { it > 0 },
                genre = savedInstanceState?.getString("genre"),
                sort = AnimeBrowseSort.entries.firstOrNull { it.name == savedInstanceState?.getString("sort") }
                    ?: AnimeBrowseSort.DATE,
            )
        }
        openWithAll = intent.getBooleanExtra("openWithAll", false)
        channelId = savedInstanceState?.getString("activeChannel") ?: intent.getStringExtra("channelId").orEmpty()
        channelName = intent.getStringExtra("channelName").orEmpty()
        channels = intent.extras?.readChannels().orEmpty()
        channels.firstOrNull { it.id == channelId }?.let(::setChannel)
        if (!openWithAll) {
            channelTags = intent.extras?.readTags("channelTags").orEmpty().ifEmpty { listOf(initialTag) }
            filters = VideoFilters(tags = listOf(initialTag))
        }
        savedInstanceState?.readTags("selectedTags")?.let { tags ->
            filters = VideoFilters(
                tags = tags,
                year = savedInstanceState.getInt("videoYear").takeIf { it > 0 },
                minimumScore = savedInstanceState.getInt("videoMinimumScore").takeIf { it > 0 },
                region = savedInstanceState.getString("videoRegion"),
                language = savedInstanceState.getString("videoLanguage"),
            )
        }
        regions.addAll(savedInstanceState?.getStringArrayList("regions").orEmpty())
        languages.addAll(savedInstanceState?.getStringArrayList("languages").orEmpty())
        channelSort = ChannelSort.entries.firstOrNull { it.name == savedInstanceState?.getString("channelSort") }
            ?: ChannelSort.DEFAULT
        adapter = VideoPosterAdapter(Glide.with(this)) { video ->
            startActivity(VideoPlayerActivity.intent(this, video.mediaKey))
        }
        binding.recycler.layoutManager = GridLayoutManager(this, 2)
        binding.recycler.adapter = adapter
        binding.recycler.itemAnimator = null
        binding.recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !recyclerView.canScrollVertically(1) && !failed) loadNext()
            }
        })
        renderChannels()
        renderTools()
        loadNext()
    }

    private fun renderTools() {
        binding.title.text = when {
            anime -> getString(R.string.catalog_anime)
            openWithAll && channels.size > 1 -> getString(R.string.catalog_navigation)
            openWithAll && channelId == SHORT_DRAMA_CHANNEL_ID -> getString(R.string.catalog_short_drama)
            else -> channelName
        }
        binding.sortAction.root.isVisible = anime || channelId == MOVIE_CHANNEL_ID
        if (anime) {
            val label = when (animeQuery.sort) {
                AnimeBrowseSort.DATE -> R.string.catalog_sort
                AnimeBrowseSort.RANK -> R.string.catalog_sort_rank_short
                AnimeBrowseSort.SCORE -> R.string.catalog_sort_score_short
                AnimeBrowseSort.HEAT -> R.string.catalog_sort_heat_short
            }
            addSortAction(label, sortLabel(animeQuery.sort), ::showSort)
            addFilterAction(animeQuery.activeFilterCount, ::showFilters)
        } else {
            if (channelId == MOVIE_CHANNEL_ID) {
                val label = when (channelSort) {
                    ChannelSort.DEFAULT -> R.string.catalog_sort
                    ChannelSort.PLAY_COUNT -> R.string.catalog_sort_plays_short
                    ChannelSort.SCORE -> R.string.catalog_sort_score_short
                }
                addSortAction(label, movieSortLabel(channelSort), ::showMovieSort)
            }
            addFilterAction(filters.activeFilterCount(defaultFilters()), ::showChannelFilters)
        }
    }

    private fun addSortAction(label: Int, selected: Int, action: () -> Unit) {
        renderResultAction(binding.sortAction, R.drawable.ic_catalog_sort, label, label != R.string.catalog_sort,
            getString(R.string.catalog_sort_description, getString(selected)), action = action)
    }

    private fun addFilterAction(count: Int, action: () -> Unit) {
        val description = if (count > 0) getString(R.string.catalog_filter_description, count)
            else getString(R.string.catalog_filter)
        renderResultAction(binding.filterAction, R.drawable.ic_catalog_filter, R.string.catalog_filter,
            count > 0, description, count, action)
    }

    private fun renderResultAction(
        item: ItemCatalogResultActionBinding,
        icon: Int,
        label: Int,
        active: Boolean,
        description: String,
        count: Int = 0,
        action: () -> Unit,
    ) {
        item.icon.setImageResource(icon)
        item.label.setText(label)
        item.count.isVisible = count > 0
        if (count > 0) item.count.text = getString(R.string.catalog_filter_count, count)
        item.root.apply {
            isSelected = active
            contentDescription = description
            setOnClickListener { action() }
        }
    }

    private fun renderChannels() {
        binding.resultChannelsScroll.isVisible = channels.size > 1
        channels.forEach { channel ->
            binding.resultChannels.addView(catalogChip(channel.name) { chip ->
                if (channel.id != channelId) {
                    setChannel(channel)
                    for (index in 0 until binding.resultChannels.childCount) {
                        binding.resultChannels.getChildAt(index).apply { isSelected = tag == channelId }
                    }
                    binding.resultChannelsScroll.smoothCenterChild(chip)
                    restart()
                }
            }.apply {
                tag = channel.id
                isSelected = channel.id == channelId
            })
        }
    }

    private fun defaultFilters() =
        VideoFilters(tags = if (channelTags.any { it.classType == 1 }) emptyList() else channelTags.take(1))

    private fun setChannel(channel: NavigationChannel) {
        channelId = channel.id
        channelName = channel.name
        channelSort = ChannelSort.DEFAULT
        channelTags = channel.tags
        regions.clear()
        languages.clear()
        filters = defaultFilters()
    }

    private fun showMovieSort() {
        val options = ChannelSort.entries
        val labels = options.map { getString(movieSortLabel(it)) }
        createOptionsSheet(getString(R.string.catalog_sort), labels, channelSort.ordinal) { index ->
            val sort = options[index]
            if (sort != channelSort) {
                channelSort = sort
                restart()
            }
        }.show()
    }

    private fun showChannelFilters() {
        val special = filters.tags.singleOrNull()?.classType == 2
        val relevant = channelTags.filter { it.classType == if (special) 2 else 1 }
        val sheet = CatalogFilterSheet(this, filters, defaultFilters()) { selection ->
            if (selection != filters) {
                filters = selection
                restart()
            }
        }
        val groups = if (special) mapOf(1 to relevant) else relevant.groupBy(NavigationTag::index).toSortedMap()
        groups.forEach { (slot, tags) ->
            val label = when (slot) {
                1 -> R.string.catalog_genre
                2 -> R.string.catalog_region
                else -> R.string.catalog_filter
            }
            val options: List<Pair<NavigationTag?, String>> =
                (if (special) emptyList() else listOf(null to getString(R.string.catalog_all))) + tags.map { it to it.name }
            sheet.row(label, options,
                { state -> state.tags.firstOrNull { special || it.index == slot } },
                { state, tag -> state.copy(tags = state.tags.filterNot { special || it.index == slot } + listOfNotNull(tag)) })
        }
        if (2 !in groups && (regions.isNotEmpty() || filters.region != null)) {
            sheet.row(R.string.catalog_region, metadataChoices(regions, filters.region),
                VideoFilters::region, { state, region -> state.copy(region = region) })
        }
        if (languages.isNotEmpty() || filters.language != null) {
            sheet.row(R.string.catalog_language, metadataChoices(languages, filters.language),
                VideoFilters::language, { state, language -> state.copy(language = language) })
        }
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        sheet.row(R.string.catalog_year, numberChoices(currentYear + 1 downTo 1960, R.string.catalog_year_value),
            VideoFilters::year, { state, year -> state.copy(year = year) })
        sheet.row(R.string.catalog_minimum_score, numberChoices(7..9, R.string.catalog_minimum_score_value),
            VideoFilters::minimumScore, { state, rating -> state.copy(minimumScore = rating) })
        sheet.show()
    }

    private fun metadataChoices(values: Set<String>, selected: String?): List<Pair<String?, String>> =
        listOf(null to getString(R.string.catalog_all)) +
            (values + listOfNotNull(selected)).sorted().map { it to it }

    private fun showSort() {
        val options = AnimeBrowseSort.entries.filter { !animeQuery.searchRequired || it != AnimeBrowseSort.DATE }
        createOptionsSheet(getString(R.string.catalog_sort), options.map { getString(sortLabel(it)) }, options.indexOf(animeQuery.sort)) {
            applyQuery(animeQuery.copy(sort = options[it]))
        }.show()
    }

    private fun showFilters() = showAnimeBrowseFilters(animeQuery, ::applyQuery)

    private fun applyQuery(query: AnimeBrowseQuery) {
        val supported = if (query.searchRequired && query.sort == AnimeBrowseSort.DATE) query.copy(sort = AnimeBrowseSort.RANK) else query
        if (supported == animeQuery) return
        animeQuery = supported
        restart()
    }

    private fun restart() {
        loadJob?.cancel()
        loadJob = null
        videos.clear()
        adapter.submitList(emptyList())
        binding.recycler.scrollToPosition(0)
        page = 1
        hasMore = true
        failed = false
        renderTools()
        loadNext()
    }

    private fun loadNext() {
        if (loadJob?.isActive == true || !hasMore) return
        failed = false
        binding.resultStatus.renderContentStatus(null)
        binding.resultSkeleton.isVisible = videos.isEmpty()
        binding.pageStatus.renderContentStatus(R.string.video_loading.takeUnless { videos.isEmpty() }, compact = true)
        val requestedFilters = filters
        val requestedQuery = animeQuery
        val requestedSort = channelSort
        val requestedChannel = channelId
        val type = if (anime) getString(R.string.anime_entry) else channelName
        loadJob = lifecycleScope.launch {
            try {
                var checked = 0
                val initialCount = videos.size
                do {
                    val result = if (anime) AppGraph.bangumiClient.browse(requestedQuery, page)
                        else repository.loadVideos(requestedChannel, requestedFilters.tags, page, sort = requestedSort)
                    ensureActive()
                    if (!anime) result.videos.forEach {
                        it.area?.let(regions::add)
                        it.language?.let(languages::add)
                    }
                    if (requestedChannel == SHORT_DRAMA_CHANNEL_ID) ShortDramaDiscovery.remember(
                        this@NavigationResultsActivity, result.videos.map(VideoSummary::mediaKey),
                    )
                    result.videos.filter(requestedFilters::matches).forEach {
                        val video = if (it.contentType.isNullOrBlank() && it.mediaType.isNullOrBlank()) it.copy(mediaType = type) else it
                        videos.putIfAbsent(video.mediaKey, video)
                    }
                    hasMore = result.hasMore
                    page++
                    checked++
                } while (hasMore && videos.size == initialCount && requestedFilters.requiresLocalFiltering && checked < MAX_FILTER_PAGES)
                val foundMore = videos.size > initialCount
                adapter.submitList(videos.values.toList()) {
                    if (foundMore && hasMore && !binding.recycler.canScrollVertically(1)) {
                        binding.recycler.post { loadNext() }
                    }
                }
                renderResultsStatus(allowContinuation = !foundMore)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                Log.w("NavigationResults", "Catalog request failed", error)
                failed = true
                adapter.submitList(videos.values.toList())
                renderResultsStatus()
            }
        }
    }

    private fun renderResultsStatus(allowContinuation: Boolean = false) {
        binding.resultSkeleton.isVisible = false
        val status = when {
            failed -> R.string.navigation_load_failed
            videos.isEmpty() && hasMore && allowContinuation -> R.string.catalog_filtered_partial
            videos.isEmpty() && !hasMore -> R.string.navigation_results_empty
            else -> null
        }
        val action = when {
            failed -> R.string.navigation_retry
            hasMore && (allowContinuation || videos.isEmpty()) -> R.string.catalog_continue_search
            else -> null
        }
        val kind = if (failed) ContentStatusKind.ERROR else ContentStatusKind.EMPTY
        val retry: (() -> Unit)? = if (action == null) null else ::loadNext
        val showingEmpty = videos.isEmpty()
        binding.resultStatus.renderContentStatus(status.takeIf { showingEmpty }, action ?: R.string.navigation_retry,
            kind, onAction = retry.takeIf { showingEmpty })
        binding.pageStatus.renderContentStatus(
            R.string.content_append_failed.takeIf { failed && !showingEmpty },
            action ?: R.string.navigation_retry, kind, compact = true, onAction = retry.takeUnless { showingEmpty },
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::binding.isInitialized) {
            outState.putInt("year", animeQuery.year ?: 0)
            outState.putInt("season", animeQuery.season ?: 0)
            outState.putInt("minimumScore", animeQuery.minimumScore ?: 0)
            outState.putString("genre", animeQuery.genre)
            outState.putString("sort", animeQuery.sort.name)
            outState.putString("channelSort", channelSort.name)
            outState.putString("activeChannel", channelId)
            outState.putParcelableArrayList("selectedTags", ArrayList(filters.tags.map(NavigationTag::toBundle)))
            outState.putInt("videoYear", filters.year ?: 0)
            outState.putInt("videoMinimumScore", filters.minimumScore ?: 0)
            outState.putString("videoRegion", filters.region)
            outState.putString("videoLanguage", filters.language)
            outState.putStringArrayList("regions", ArrayList(regions))
            outState.putStringArrayList("languages", ArrayList(languages))
        }
        super.onSaveInstanceState(outState)
    }

    private fun sortLabel(sort: AnimeBrowseSort) = when (sort) {
        AnimeBrowseSort.DATE -> R.string.catalog_anime_date
        AnimeBrowseSort.RANK -> R.string.catalog_anime_rank
        AnimeBrowseSort.SCORE -> R.string.catalog_anime_score
        AnimeBrowseSort.HEAT -> R.string.catalog_anime_heat
    }

    private fun movieSortLabel(sort: ChannelSort) = when (sort) {
        ChannelSort.DEFAULT -> R.string.catalog_sort_default
        ChannelSort.PLAY_COUNT -> R.string.catalog_sort_plays
        ChannelSort.SCORE -> R.string.catalog_anime_score
    }

    companion object {
        private const val MOVIE_CHANNEL_ID = "3"
        private const val MAX_FILTER_PAGES = 4

        fun intent(context: Context, channel: NavigationChannel, tag: NavigationTag): Intent =
            Intent(context, NavigationResultsActivity::class.java)
                .putExtra("channelId", channel.id).putExtra("channelName", channel.name)
                .putExtra("tagId", tag.id).putExtra("tagName", tag.name)
                .putExtra("classType", tag.classType).putExtra("index", tag.index).putExtra("subId", tag.subId)
                .putParcelableArrayListExtra("channelTags", ArrayList(channel.tags.map(NavigationTag::toBundle)))

        internal fun forAnime(context: Context) =
            Intent(context, NavigationResultsActivity::class.java).putExtra("anime", true)

        internal fun forChannels(context: Context, channels: List<NavigationChannel>, requestedId: String?): Intent {
            val initial = channels.firstOrNull { it.id == requestedId } ?: channels.first()
            return Intent(context, NavigationResultsActivity::class.java)
                .putExtra("openWithAll", true)
                .putExtra("channelId", initial.id)
                .putParcelableArrayListExtra("channels", ArrayList(channels.map {
                    bundleOf("id" to it.id, "name" to it.name, "tags" to ArrayList(it.tags.map(NavigationTag::toBundle)))
                }))
        }
    }
}

private fun NavigationTag.toBundle() = bundleOf("id" to id, "name" to name, "type" to classType, "slot" to index, "subId" to subId)

private fun Bundle.readTags(key: String): List<NavigationTag>? =
    BundleCompat.getParcelableArrayList(this, key, Bundle::class.java)?.map {
        NavigationTag(it.getString("id").orEmpty(), it.getString("name").orEmpty(), it.getInt("type"),
            it.getInt("slot"), it.getString("subId").orEmpty())
    }

private fun Bundle.readChannels(): List<NavigationChannel>? =
    BundleCompat.getParcelableArrayList(this, "channels", Bundle::class.java)?.map {
        NavigationChannel(it.getString("id").orEmpty(), it.getString("name").orEmpty(), it.readTags("tags").orEmpty())
    }


internal data class VideoFilters(
    val tags: List<NavigationTag> = emptyList(),
    val year: Int? = null,
    val minimumScore: Int? = null,
    val region: String? = null,
    val language: String? = null,
) {
    val requiresLocalFiltering get() = localFilterCount > 0
    private val localFilterCount get() = listOfNotNull(year, minimumScore, region, language).size

    fun activeFilterCount(defaults: VideoFilters): Int = tags.count { it !in defaults.tags } + localFilterCount

    fun matches(video: VideoSummary): Boolean {
        if (region != null && video.area != region) return false
        if (language != null && video.language != language) return false
        val publishedYear = video.releaseDate?.take(4)?.toIntOrNull() ?: video.year?.toIntOrNull()
        if (year != null && publishedYear != year) return false
        val score = video.score?.trim()?.toDoubleOrNull()
        return minimumScore == null || (score != null && score >= minimumScore && score <= 10)
    }
}
