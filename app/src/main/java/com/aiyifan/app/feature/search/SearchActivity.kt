package com.aiyifan.app.feature.search

import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.feature.startup.StartupActivity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.BuildConfig
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.renderContentStatus
import com.aiyifan.app.core.ui.ContentStatusKind
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.AnimeConfigMissing
import com.aiyifan.app.core.data.anime.AnimeSearchSource
import com.aiyifan.app.core.data.anime.AnimeSourceKey
import com.aiyifan.app.core.data.anime.BANGUMI_SOURCE_ID
import com.aiyifan.app.feature.anime.showAnimeSources
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.core.ui.showDestructiveConfirmation
import com.aiyifan.app.core.ui.SearchPageState
import com.aiyifan.app.core.ui.SearchResultAdapter
import com.aiyifan.app.core.ui.SearchSuggestionAdapter
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.panelEasing
import com.aiyifan.app.core.ui.panelMotionEnabled
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.databinding.ActivitySearchBinding
import com.aiyifan.app.feature.video.VideoPlayerActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray

class SearchActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySearchBinding
    private lateinit var resultAdapter: SearchResultAdapter
    private lateinit var suggestionAdapter: SearchSuggestionAdapter
    private val anime by lazy { BuildConfig.ANIME_ENABLED && intent.getBooleanExtra(EXTRA_ANIME, false) }
    private val historyPrefs by lazy {
        getSharedPreferences(if (anime) ANIME_PREFS_NAME else PREFS_NAME, Context.MODE_PRIVATE)
    }
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var resultDetailsJob: Job? = null
    private var resultDetailsLoader: SearchResultDetailsLoader? = null
    private var searchRequestVersion = 0L
    private var historyExpanded = false
    private var preferredSource = AnimeSearchSource(BANGUMI_SOURCE_ID, "")
    private val displayedSourceId = MutableStateFlow(BANGUMI_SOURCE_ID)

    override fun onCreate(savedInstanceState: Bundle?) {
        if (StartupSession.mode != AppMode.ONLINE) {
            super.onCreate(null)
            StartupActivity.restart(this)
            return
        }
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarsPadding(left = true, right = true, bottom = true)
        binding.topBar.applySystemBarsPadding(top = true, growHeight = true)

        if (anime) {
            binding.searchEdit.setHint(R.string.anime_search_hint)
            preferredSource = AnimeSearchSource(
                savedInstanceState?.getString(STATE_SOURCE) ?: BANGUMI_SOURCE_ID,
                savedInstanceState?.getString(STATE_SOURCE_NAME) ?: getString(R.string.anime_source_bangumi),
            )
            binding.animeSearchSource.isVisible = true
            renderSource(animate = false)
            binding.animeSearchSource.setOnClickListener {
                showAnimeSources(displayedSourceId, onUpdated = {
                    if (preferredSource.id != BANGUMI_SOURCE_ID && binding.searchEdit.text.isNotBlank()) executeSearch()
                }) { id, name ->
                    if (id != preferredSource.id || id != displayedSourceId.value) {
                        preferredSource = AnimeSearchSource(id, name)
                        renderSource()
                        if (binding.searchEdit.text.isNotBlank()) executeSearch()
                    }
                }
            }
        }
        setupLists()
        setupInteractions()
        renderInitialState()
    }

    private fun renderSource(source: AnimeSearchSource = preferredSource, animate: Boolean = true) {
        val button = binding.animeSearchSource
        val label = getString(R.string.anime_source_label, source.name)
        val changed = displayedSourceId.value != source.id || button.text.toString() != label
        displayedSourceId.value = source.id
        if (!changed) return
        button.animate().cancel()
        button.text = label
        if (animate && button.isLaidOut && panelMotionEnabled()) {
            button.alpha = 0.65f
            button.animate().alpha(1f).setDuration(180L).setInterpolator(panelEasing).start()
        } else {
            button.alpha = 1f
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SOURCE, preferredSource.id)
        outState.putString(STATE_SOURCE_NAME, preferredSource.name)
    }

    private fun setupLists() {
        resultAdapter = SearchResultAdapter(
            anime = anime,
            onClick = { video -> openResult(video, autoPlay = false) },
            onPlayClick = { video -> openResult(video, autoPlay = anime) },
        )
        binding.resultRecycler.layoutManager = LinearLayoutManager(this)
        binding.resultRecycler.adapter = resultAdapter
        binding.resultRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                recyclerView.post { loadVisibleResultDetails() }
            }
        })

        suggestionAdapter = SearchSuggestionAdapter { suggestion ->
            binding.searchEdit.setText(suggestion.keyword)
            binding.searchEdit.setSelection(suggestion.keyword.length)
            executeSearch()
        }
        binding.suggestionRecycler.layoutManager = LinearLayoutManager(this)
        binding.suggestionRecycler.adapter = suggestionAdapter
    }

    private fun openResult(video: VideoSummary, autoPlay: Boolean) {
        val source = AnimeSourceKey.parse(video.mediaKey)?.sourceId
        startActivity(VideoPlayerActivity.intent(this, video.mediaKey, autoPlayAnime = autoPlay, preferredAnimeSource = source))
    }

    private fun setupInteractions() {
        binding.backButton.setOnClickListener { finish() }
        binding.searchButton.setOnClickListener { executeSearch() }
        binding.searchEdit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                executeSearch()
                true
            } else {
                false
            }
        }
        binding.searchEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(editable: Editable?) {
                requestSuggestions(editable?.toString().orEmpty().trim())
            }
        })
        binding.expandHistoryButton.setOnClickListener {
            historyExpanded = !historyExpanded
            renderHistory()
        }
        binding.clearHistoryButton.setOnClickListener { confirmClearHistory() }
    }

    private fun requestSuggestions(keyword: String) {
        suggestionJob?.cancel()
        searchJob?.cancel()
        clearResultDetails()
        searchRequestVersion++
        if (anime) renderSource()
        if (keyword.isBlank()) {
            renderInitialState()
            return
        }
        binding.initialScroll.isVisible = false
        binding.resultsContainer.isVisible = false
        binding.suggestionRecycler.isVisible = !anime
        if (anime) return
        suggestionAdapter.submitList(emptyList())
        suggestionJob = lifecycleScope.launch {
            delay(SUGGESTION_DELAY_MS)
            runCatching { AppGraph.catalogRepository.searchSuggestions(keyword) }
                .onSuccess { suggestions ->
                    if (binding.searchEdit.text.toString().trim() == keyword) {
                        suggestionAdapter.submitList(suggestions)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (binding.searchEdit.text.toString().trim() == keyword) {
                        suggestionAdapter.submitList(emptyList())
                    }
                }
        }
    }

    private fun executeSearch(retrySourceInitialization: Boolean = false) {
        val keyword = binding.searchEdit.text.toString().trim()
        if (keyword.isEmpty()) {
            binding.searchEdit.error = if (anime) getString(R.string.anime_search_hint) else "请输入搜索内容"
            binding.searchEdit.requestFocus()
            return
        }
        suggestionJob?.cancel()
        searchJob?.cancel()
        clearResultDetails()
        val requestVersion = ++searchRequestVersion
        val selectedSource = preferredSource
        binding.initialScroll.isVisible = false
        binding.suggestionRecycler.isVisible = false
        renderSearchState(SearchPageState.Loading)
        searchJob = lifecycleScope.launch {
            runCatching {
                if (anime) {
                    val hit = AppGraph.animeCatalog.searchWithFallback(
                        keyword, selectedSource, getString(R.string.anime_source_bangumi), retrySourceInitialization,
                    ) { source ->
                        if (isCurrentSearch(requestVersion)) renderSource(source)
                    }
                    hit?.videos.orEmpty() to hit?.source
                } else {
                    AppGraph.catalogRepository.searchVideos(keyword) to null
                }
            }
                .onSuccess { (results, matchedSource) ->
                    if (!isCurrentSearch(requestVersion)) return@onSuccess
                    if (matchedSource != null) preferredSource = matchedSource
                    if (anime) renderSource()
                    saveKeyword(keyword)
                    renderSearchState(
                        if (results.isEmpty()) SearchPageState.Empty else SearchPageState.Success,
                        results,
                    )
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (isCurrentSearch(requestVersion)) {
                        if (anime) renderSource()
                        renderSearchState(
                            SearchPageState.Failure,
                            failure = if (error is AnimeConfigMissing) R.string.anime_source_missing else R.string.search_results_failed,
                        )
                    }
                }
        }
    }

    private fun isCurrentSearch(requestVersion: Long): Boolean =
        requestVersion == searchRequestVersion && !isFinishing

    private fun renderSearchState(
        state: SearchPageState,
        results: List<VideoSummary> = emptyList(),
        failure: Int = R.string.search_results_failed,
    ) {
        val loading = state == SearchPageState.Loading
        if (loading && binding.searchSkeleton.childCount == 0) {
            val posterHeight = resources.getDimensionPixelSize(R.dimen.dp_187)
            repeat(resources.displayMetrics.heightPixels / posterHeight + 1) {
                layoutInflater.inflate(R.layout.item_search_result_skeleton, binding.searchSkeleton)
            }
        }
        binding.resultsContainer.isVisible = state.showResults
        binding.searchSkeleton.isVisible = loading
        binding.resultRecycler.isVisible = state != SearchPageState.Loading
        resultAdapter.submitList(results)
        if (state == SearchPageState.Success) {
            resultDetailsLoader = SearchResultDetailsLoader(AppGraph.catalogRepository::getVideoDetail)
            binding.resultRecycler.doOnNextLayout { recycler ->
                recycler.post { loadVisibleResultDetails() }
            }
        }
        val message = when (state) {
            SearchPageState.Loading, SearchPageState.Success -> null
            SearchPageState.Empty -> if (anime) R.string.anime_search_empty else R.string.search_results_empty
            SearchPageState.Failure -> failure
        }
        binding.searchStatus.renderContentStatus(
            message,
            kind = when (state) {
                SearchPageState.Empty -> ContentStatusKind.EMPTY
                SearchPageState.Failure -> ContentStatusKind.ERROR
                else -> null
            },
            detectOffline = failure != R.string.anime_source_missing,
            onAction = if (state.showRetry) ({ executeSearch(retrySourceInitialization = true) }) else null,
        )
    }

    private fun loadVisibleResultDetails() {
        val loader = resultDetailsLoader ?: return
        if (resultDetailsJob?.isActive == true ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) return
        val recycler = binding.resultRecycler
        if (!recycler.isShown || recycler.hasPendingAdapterUpdates()) return
        val layout = recycler.layoutManager as LinearLayoutManager
        resultDetailsJob = lifecycleScope.launch {
            loader.loadVisible(
                visibleKeys = {
                    resultAdapter.detailKeysInRange(
                        layout.findFirstVisibleItemPosition(),
                        layout.findLastVisibleItemPosition(),
                    )
                },
                onLoaded = resultAdapter::updateDetails,
            )
        }
    }

    private fun clearResultDetails() {
        resultDetailsJob?.cancel()
        resultDetailsJob = null
        resultDetailsLoader = null
    }

    private fun renderInitialState() {
        binding.initialScroll.isVisible = true
        binding.suggestionRecycler.isVisible = false
        binding.resultsContainer.isVisible = false
        renderHistory()
    }

    private fun renderHistory() {
        val history = readHistory()
        val visibleHistory = if (historyExpanded) history else history.take(HISTORY_PREVIEW_SIZE)
        renderKeywords(binding.historyContainer, visibleHistory)
        binding.clearHistoryButton.isVisible = history.isNotEmpty()
        binding.expandHistoryButton.isVisible = history.size > HISTORY_PREVIEW_SIZE
        binding.expandHistoryButton.text = if (historyExpanded) "收起" else "展开"
    }

    private fun renderKeywords(container: ViewGroup, keywords: List<String>) {
        container.removeAllViews()
        keywords.forEach { keyword ->
            container.addView(TextView(this).apply {
                text = keyword
                setTextColor(getColor(R.color.text_primary))
                textSize = 14f
                setBackgroundResource(R.drawable.bg_chip)
                isClickable = true
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setOnClickListener {
                    binding.searchEdit.setText(keyword)
                    binding.searchEdit.setSelection(keyword.length)
                    executeSearch()
                }
            })
        }
        if (keywords.isEmpty() && container == binding.historyContainer) {
            container.addView(TextView(this).apply {
                text = "暂无搜索历史"
                setTextColor(getColor(R.color.text_secondary))
                textSize = 14f
            })
        }
    }

    private fun readHistory(): List<String> {
        val stored = historyPrefs.getString(HISTORY_KEY, null)
        if (stored != null) {
            return runCatching {
                val values = JSONArray(stored)
                List(values.length()) { index -> values.optString(index).trim() }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList())
        }
        val legacy = historyPrefs.getStringSet(LEGACY_HISTORY_KEY, emptySet()).orEmpty().toList()
        if (legacy.isNotEmpty()) writeHistory(legacy)
        return legacy
    }

    private fun saveKeyword(keyword: String) {
        writeHistory((listOf(keyword) + readHistory().filterNot { it.equals(keyword, ignoreCase = true) }).take(HISTORY_LIMIT))
    }

    private fun writeHistory(keywords: List<String>) {
        historyPrefs.edit()
            .putString(HISTORY_KEY, JSONArray(keywords).toString())
            .remove(LEGACY_HISTORY_KEY)
            .apply()
    }

    private fun confirmClearHistory() {
        showDestructiveConfirmation(
            R.string.search_history_clear_title,
            getString(R.string.search_history_clear_message),
            R.string.search_history_clear_action,
        ) {
            historyPrefs.edit().remove(HISTORY_KEY).remove(LEGACY_HISTORY_KEY).apply()
            historyExpanded = false
            renderHistory()
            Toast.makeText(this, R.string.search_history_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        loadVisibleResultDetails()
    }

    override fun onStop() {
        resultDetailsJob?.cancel()
        resultDetailsJob = null
        super.onStop()
    }

    override fun onDestroy() {
        suggestionJob?.cancel()
        searchJob?.cancel()
        clearResultDetails()
        super.onDestroy()
    }

    companion object {
        internal fun animeIntent(context: Context): Intent =
            Intent(context, SearchActivity::class.java).putExtra(EXTRA_ANIME, true)

        private const val EXTRA_ANIME = "anime"
        private const val STATE_SOURCE = "anime_search_source"
        private const val STATE_SOURCE_NAME = "anime_search_source_name"
        private const val ANIME_PREFS_NAME = "anime_search_history"
        private const val PREFS_NAME = "search_history"
        private const val HISTORY_KEY = "history_ordered"
        private const val LEGACY_HISTORY_KEY = "keywords"
        private const val HISTORY_LIMIT = 20
        private const val HISTORY_PREVIEW_SIZE = 10
        private const val SUGGESTION_DELAY_MS = 300L
    }
}
