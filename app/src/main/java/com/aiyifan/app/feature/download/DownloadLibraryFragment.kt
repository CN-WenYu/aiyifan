@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.aiyifan.app.feature.download

import androidx.activity.OnBackPressedCallback
import com.aiyifan.app.core.ui.showDestructiveConfirmation
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.exoplayer.offline.Download
import androidx.recyclerview.widget.LinearLayoutManager
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.download.DownloadTask
import com.aiyifan.app.databinding.FragmentDownloadLibraryBinding
import com.aiyifan.app.feature.main.MainActivity
import com.aiyifan.app.feature.video.VideoPlayerActivity
import com.google.android.material.appbar.AppBarLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class DownloadLibraryFragment : Fragment(R.layout.fragment_download_library) {
    private val repository get() = AppGraph.downloadRepository
    private var films = emptyList<DownloadFilm>()

    private var views: FragmentDownloadLibraryBinding? = null
    private var editing = false
    private val selected = linkedSetOf<String>()
    private val exitEdit = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setEditing(false)
    }
    private val adapter = DownloadFilmAdapter(::playFilm, ::clickFilm) { key ->
        if (films.any { it.detail.mediaKey == key }) {
            editing = true
            selected.add(key)
            render()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentDownloadLibraryBinding.bind(view)
        views = binding
        editing = savedInstanceState?.getBoolean("editing") ?: editing
        savedInstanceState?.getStringArrayList("selectedFilms")?.let { selected.addAll(it) }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, exitEdit)
        binding.editLibrary.setOnClickListener { setEditing(!editing) }
        binding.editActions.selectAll.setOnClickListener {
            if (selected.size == films.size) selected.clear() else selected.addAll(films.map { it.detail.mediaKey })
            render()
        }
        binding.editActions.removeSelected.setOnClickListener { confirmRemoveFilms() }
        val layoutManager = LinearLayoutManager(requireContext())
        binding.films.layoutManager = layoutManager
        binding.films.adapter = adapter
        binding.films.itemAnimator = null
        configureAppBar(binding, layoutManager)
        binding.queueEntry.setOnClickListener { startActivity(Intent(requireContext(), DownloadsActivity::class.java)) }
        binding.browseHome.setOnClickListener { (requireActivity() as MainActivity).selectHome() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    repository.awaitLoaded()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    showFailure()
                }
                combine(repository.tasks, repository.pendingCompletedRemovals) { tasks, _ -> tasks }
                    .collect(::renderDownloads)
            }
        }
    }

    private fun configureAppBar(binding: FragmentDownloadLibraryBinding, layoutManager: LinearLayoutManager) {
        val appBar = binding.downloadAppBar
        val list = binding.films
        fun contentOverflows(): Boolean {
            if (!list.isVisible) return false
            if (list.canScrollVertically(-1) || list.canScrollVertically(1)) return true
            val lastRow = layoutManager.findViewByPosition(layoutManager.itemCount - 1) ?: return false
            // ScrollingViewBehavior includes any collapsible app bar height in the list viewport.
            val expandedListBottom = list.height - appBar.totalScrollRange - list.paddingBottom
            return layoutManager.getDecoratedBottom(lastRow) > expandedListBottom
        }

        var collapsible = false
        binding.downloadScrollArea.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val overflows = contentOverflows()
            if (overflows == collapsible) return@addOnLayoutChangeListener
            collapsible = overflows
            // Material uses the same scroll flags for layout, gestures and accessibility actions.
            val flags = if (overflows) {
                AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL or AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS or
                    AppBarLayout.LayoutParams.SCROLL_FLAG_SNAP
            } else {
                AppBarLayout.LayoutParams.SCROLL_FLAG_NO_SCROLL
            }
            appBar.children.forEach { (it.layoutParams as AppBarLayout.LayoutParams).scrollFlags = flags }
            appBar.setExpanded(true, false)
        }
    }

    private fun renderDownloads(tasks: List<DownloadTask>) {
        val pending = repository.pendingCompletedRemovals.value
        val entries = tasks.filterNot { it.id in pending }.mapNotNull(DownloadTask::completedLibraryDownload)
        films = downloadFilms(entries, repository::filmSnapshot)
        selected.retainAll(films.map { it.detail.mediaKey }.toSet())
        if (films.isEmpty()) editing = false
        render()
    }

    private fun render() {
        val binding = views ?: return
        val pending = repository.pendingCompletedRemovals.value
        val queue = repository.tasks.value.filter { it.inQueue && it.id !in pending }
        adapter.submitList(films.map {
            val key = it.detail.mediaKey
            DownloadFilmRow(it, repository.posterFile(key), editing, key in selected)
        })
        exitEdit.isEnabled = editing && !isHidden
        binding.editLibrary.isVisible = films.isNotEmpty()
        binding.editLibrary.setText(if (editing) R.string.download_done else R.string.download_edit)
        binding.editActions.renderSelection(editing, selected.size, films.size)
        binding.libraryHeader.isVisible = films.isNotEmpty()
        binding.filmCount.text = getString(R.string.download_film_count, films.size)
        binding.queueEntry.isVisible = !editing && queue.isNotEmpty()
        binding.queueSummary.text = queueSummary(queue)
        binding.films.isVisible = films.isNotEmpty()
        binding.emptyScroll.isVisible = films.isEmpty()
        binding.browseHome.isVisible = queue.isEmpty()
        binding.emptyMessage.setText(if (queue.isEmpty()) R.string.download_library_empty else R.string.download_library_pending)
    }

    private fun clickFilm(key: String) {
        if (editing) {
            if (films.none { it.detail.mediaKey == key }) return
            if (!selected.add(key)) selected.remove(key)
            render()
        } else showEpisodes(key)
    }

    private fun setEditing(enabled: Boolean) {
        editing = enabled
        selected.clear()
        render()
    }

    private fun confirmRemoveFilms() {
        val targets = films.filter { it.detail.mediaKey in selected }
        val ids = targets.flatMap { film -> film.completed.map { it.id } }
        if (ids.isEmpty()) return
        (requireActivity() as AppCompatActivity).showDestructiveConfirmation(
            R.string.download_library_delete_title,
            getString(R.string.download_remove_films, targets.size, ids.size),
            R.string.download_delete,
        ) {
            setEditing(false)
            remove(ids)
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden && editing) setEditing(false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("editing", editing)
        outState.putStringArrayList("selectedFilms", ArrayList(selected))
    }

    private fun queueSummary(queue: List<DownloadTask>): String {
        fun status(task: DownloadTask) = if (task.metadata == null) R.string.download_unreadable else repository.episodeState(task).label()
        if (films.isEmpty() && queue.isNotEmpty()) {
            val first = queue.firstOrNull { it.download.state == Download.STATE_DOWNLOADING } ?: queue.first()
            return listOfNotNull(first.metadata?.detail?.title, first.metadata?.episode?.episodeTitle, getString(status(first))).joinToString(" · ")
        }
        return queue.groupingBy(::status).eachCount().entries.joinToString(" · ") { (label, count) ->
            getString(R.string.download_task_count, count, getString(label))
        }
    }

    private fun playFilm(mediaKey: String) {
        val film = films.firstOrNull { it.detail.mediaKey == mediaKey } ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val history = AppGraph.catalogRepository.latestHistory(setOf(mediaKey))[mediaKey]
            val available = film.completed.filter { repository.playableDownload(it.id) != null }
            if (isResumed) film.copy(completed = available).playId(history?.episodeKey)?.let(::play)
        }
    }

    private fun play(id: String) {
        repository.playableDownload(id)?.metadata?.let {
            startActivity(VideoPlayerActivity.offlineIntent(requireContext(), id, it.detail.mediaKey))
        }
    }

    private fun showEpisodes(mediaKey: String) {
        val film = films.firstOrNull { it.detail.mediaKey == mediaKey } ?: return
        startActivity(DownloadCollectionActivity.intent(requireContext(), film.detail))
    }

    private fun remove(ids: List<String>) {
        val removal = repository.removeCompleted(ids)
        viewLifecycleOwner.lifecycleScope.launch {
            if (!removal.await()) showFailure()
        }
    }

    private fun showFailure() {
        Toast.makeText(requireContext(), R.string.download_operation_failed, Toast.LENGTH_LONG).show()
    }

    override fun onDestroyView() {
        views?.films?.adapter = null
        views = null
        super.onDestroyView()
    }
}
