package com.aiyifan.app.feature.search

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.ShortDramaDiscovery
import com.aiyifan.app.core.data.anime.AnimeConfigMissing
import com.aiyifan.app.core.data.anime.AnimeSearchSource
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.core.ui.SearchPageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class SearchViewModel(
    private val anime: Boolean,
    private val bangumiName: String,
    initialSource: AnimeSearchSource,
    val history: SearchHistory,
    private val shortDramaApplication: Application? = null,
) : ViewModel() {
    data class State(
        val preferredSource: AnimeSearchSource,
        val displayedSource: AnimeSearchSource = preferredSource,
        val submission: Submission? = null,
    )

    data class Submission(
        val id: Long,
        val keyword: String,
        val page: SearchPageState,
        val results: List<VideoSummary> = emptyList(),
        val failure: Int = R.string.search_results_failed,
    )

    private val mutableState = MutableStateFlow(State(initialSource))
    val state = mutableState.asStateFlow()
    private var searchJob: Job? = null
    private var nextSubmissionId = 0L

    fun editQuery() {
        searchJob?.cancel()
        mutableState.value = State(state.value.preferredSource)
    }

    fun selectSource(source: AnimeSearchSource, keyword: String) {
        val current = state.value
        if (source.id == current.preferredSource.id && source.id == current.displayedSource.id) return
        searchJob?.cancel()
        mutableState.value = State(source)
        if (keyword.isNotEmpty()) search(keyword)
    }

    fun retry() {
        val failed = state.value.submission?.takeIf { it.page == SearchPageState.Failure } ?: return
        search(failed.keyword, retrySourceInitialization = true)
    }

    fun search(keyword: String, retrySourceInitialization: Boolean = false) {
        searchJob?.cancel()
        val preferred = state.value.preferredSource
        val loading = Submission(++nextSubmissionId, keyword, SearchPageState.Loading)
        mutableState.value = State(preferred, submission = loading)
        searchJob = viewModelScope.launch {
            try {
                val hit = if (anime) {
                    AppGraph.animeCatalog.searchWithFallback(keyword, preferred, bangumiName, retrySourceInitialization) { source ->
                        ensureActive()
                        mutableState.value = state.value.copy(displayedSource = source)
                    }
                } else null
                val found = if (anime) hit?.videos.orEmpty() else AppGraph.catalogRepository.searchVideos(keyword)
                val results = shortDramaApplication?.let { application ->
                    found.filter { ShortDramaDiscovery.matches(application, it) }
                } ?: found
                ensureActive()
                history.save(keyword)
                val page = if (results.isEmpty()) SearchPageState.Empty else SearchPageState.Success
                mutableState.value = State(hit?.source ?: preferred, submission = loading.copy(page = page, results = results))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                val message = if (error is AnimeConfigMissing) R.string.anime_source_missing else R.string.search_results_failed
                mutableState.value = State(preferred, submission = loading.copy(page = SearchPageState.Failure, failure = message))
            }
        }
    }
}
