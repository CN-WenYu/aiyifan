package com.aiyifan.app.feature.search

import androidx.core.view.isEmpty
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
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aiyifan.app.BuildConfig
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.renderContentStatus
import com.aiyifan.app.core.ui.ContentStatusKind
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.AnimeSearchSource
import com.aiyifan.app.core.data.anime.AnimeSourceKey
import com.aiyifan.app.core.data.anime.BANGUMI_SOURCE_ID
import com.aiyifan.app.core.data.anime.isAnimeKey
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

class SearchActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySearchBinding
    private lateinit var resultAdapter: SearchResultAdapter
    private lateinit var suggestionAdapter: SearchSuggestionAdapter
    private val anime by lazy { BuildConfig.ANIME_ENABLED && intent.getBooleanExtra(EXTRA_ANIME, false) }
    private val shortDrama by lazy { intent.getBooleanExtra(EXTRA_SHORT_DRAMA, false) }
    private lateinit var model: SearchViewModel
    private var suggestionJob: Job? = null
    private var resultDetailsJob: Job? = null
    private var resultDetailsLoader: SearchResultDetailsLoader? = null
    private var historyExpanded = false
    private var restoringInput = false
    private var renderedSubmission: SearchViewModel.Submission? = null
    private val displayedSourceId = MutableStateFlow(BANGUMI_SOURCE_ID)

    override fun onCreate(savedInstanceState: Bundle?) {
        if (StartupSession.mode != AppMode.ONLINE) {
            super.onCreate(null)
            StartupActivity.restart(this)
            return
        }
        super.onCreate(savedInstanceState)
        val bangumiName = getString(R.string.anime_source_bangumi)
        model = ViewModelProvider(this, viewModelFactory {
            initializer {
                SearchViewModel(
                    anime,
                    bangumiName,
                    AnimeSearchSource(
                        savedInstanceState?.getString(STATE_SOURCE) ?: BANGUMI_SOURCE_ID,
                        savedInstanceState?.getString(STATE_SOURCE_NAME) ?: bangumiName,
                    ),
                    SearchHistory(applicationContext, anime, shortDrama),
                    if (shortDrama) application else null,
                )
            }
        })[SearchViewModel::class.java]
        setupEdgeToEdge()
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarsPadding(left = true, right = true, bottom = true)
        binding.topBar.applySystemBarsPadding(top = true, growHeight = true)

        if (shortDrama) binding.searchEdit.setHint(R.string.catalog_search_short)
        if (anime) {
            binding.searchEdit.setHint(R.string.anime_search_hint)
            binding.animeSearchSource.isVisible = true
            binding.animeSearchSource.setOnClickListener {
                showAnimeSources(displayedSourceId, onUpdated = {
                    if (model.state.value.preferredSource.id != BANGUMI_SOURCE_ID && binding.searchEdit.text.isNotBlank()) {
                        executeSearch()
                    }
                }) { id, name ->
                    suggestionJob?.cancel()
                    model.selectSource(AnimeSearchSource(id, name), binding.searchEdit.text.toString().trim())
                }
            }
        }
        setupLists()
        model.state.value.submission?.let { binding.searchEdit.setText(it.keyword) }
        setupInteractions()
        renderInitialState()
        renderState(model.state.value, animateSource = false)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { renderState(it) }
            }
        }
    }

    private fun renderState(state: SearchViewModel.State, animateSource: Boolean = true) {
        if (anime) renderSource(state.displayedSource, animateSource)
        val submission = state.submission
        if (submission === renderedSubmission) return
        renderedSubmission = submission
        clearResultDetails()
        if (submission == null) return
        binding.initialScroll.isVisible = false
        binding.suggestionRecycler.isVisible = false
        renderSearchState(submission.page, submission.results, submission.failure)
    }

    private fun renderSource(source: AnimeSearchSource, animate: Boolean) {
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
        if (!::model.isInitialized) return
        outState.putString(STATE_SOURCE, model.state.value.preferredSource.id)
        outState.putString(STATE_SOURCE_NAME, model.state.value.preferredSource.name)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        restoringInput = true
        try {
            super.onRestoreInstanceState(savedInstanceState)
        } finally {
            restoringInput = false
        }
        if (::model.isInitialized && model.state.value.submission == null) {
            requestSuggestions(binding.searchEdit.text.toString().trim())
        }
    }

    private fun setupLists() {
        resultAdapter = SearchResultAdapter(
            anime = anime,
            onClick = { video -> openResult(video, autoPlay = video.mediaKey.isAnimeKey()) },
            onPlayClick = { video -> openResult(video, autoPlay = anime || video.mediaKey.isAnimeKey()) },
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
                if (restoringInput) return
                model.editQuery()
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
        clearResultDetails()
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

    private fun executeSearch() {
        val keyword = binding.searchEdit.text.toString().trim()
        if (keyword.isEmpty()) {
            binding.searchEdit.error = if (anime) getString(R.string.anime_search_hint) else "请输入搜索内容"
            binding.searchEdit.requestFocus()
            return
        }
        suggestionJob?.cancel()
        model.search(keyword)
    }

    private fun renderSearchState(
        state: SearchPageState,
        results: List<VideoSummary> = emptyList(),
        failure: Int = R.string.search_results_failed,
    ) {
        val loading = state == SearchPageState.Loading
        if (loading && binding.searchSkeleton.isEmpty()) {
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
            onAction = if (state.showRetry) model::retry else null,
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
        val history = model.history.read()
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

    private fun confirmClearHistory() {
        showDestructiveConfirmation(
            R.string.search_history_clear_title,
            getString(R.string.search_history_clear_message),
            R.string.search_history_clear_action,
        ) {
            model.history.clear()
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
        clearResultDetails()
        super.onDestroy()
    }

    companion object {
        internal fun animeIntent(context: Context): Intent =
            Intent(context, SearchActivity::class.java).putExtra(EXTRA_ANIME, true)

        internal fun shortDramaIntent(context: Context): Intent =
            Intent(context, SearchActivity::class.java).putExtra(EXTRA_SHORT_DRAMA, true)

        private const val EXTRA_ANIME = "anime"
        private const val EXTRA_SHORT_DRAMA = "shortDrama"
        private const val STATE_SOURCE = "anime_search_source"
        private const val STATE_SOURCE_NAME = "anime_search_source_name"
        private const val HISTORY_PREVIEW_SIZE = 10
        private const val SUGGESTION_DELAY_MS = 300L
    }
}
