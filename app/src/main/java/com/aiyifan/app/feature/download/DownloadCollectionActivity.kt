@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.aiyifan.app.feature.download

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.util.Log
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.download.DownloadTask
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.WatchHistory
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.core.ui.showDestructiveConfirmation
import com.aiyifan.app.databinding.ActivityDownloadCollectionBinding
import com.aiyifan.app.feature.video.VideoPlayerActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class DownloadCollectionActivity : AppCompatActivity() {
    private lateinit var binding: ActivityDownloadCollectionBinding
    private lateinit var mediaKey: String
    private val repository get() = AppGraph.downloadRepository
    private var completed = emptyList<LibraryDownload>()
    private var histories = emptyMap<String, WatchHistory>()
    private val selected = linkedSetOf<String>()
    private var editing = false
    private val exitEdit = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setEditing(false)
    }
    private val adapter = DownloadCollectionAdapter(::clickEpisode, ::longPressEpisode)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mediaKey = intent.getStringExtra(EXTRA_KEY)?.takeIf(String::isNotBlank) ?: run {
            finish()
            return
        }
        editing = savedInstanceState?.getBoolean(STATE_EDITING) ?: false
        savedInstanceState?.getStringArrayList(STATE_SELECTED)?.let(selected::addAll)
        setupEdgeToEdge()
        binding = ActivityDownloadCollectionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarsPadding(left = true, top = true, right = true, bottom = true)
        binding.collectionTitle.text = intent.getStringExtra(EXTRA_TITLE)
        binding.collectionTitle.isSelected = true
        ViewCompat.setAccessibilityHeading(binding.collectionTitle, true)
        binding.backButton.setOnClickListener { finish() }
        binding.editButton.setOnClickListener { setEditing(!editing) }
        onBackPressedDispatcher.addCallback(this, exitEdit)
        exitEdit.isEnabled = editing
        binding.episodes.layoutManager = LinearLayoutManager(this)
        binding.episodes.adapter = adapter
        binding.episodes.itemAnimator = null
        binding.editActions.selectAll.setOnClickListener {
            val available = selectableIds()
            if (selected.size == available.size) selected.clear() else selected.addAll(available)
            render()
        }
        binding.editActions.removeSelected.setOnClickListener { confirmRemoval() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    repository.awaitLoaded()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Could not load downloads", error)
                    showFailure()
                }
                try {
                    histories = AppGraph.catalogRepository.episodeHistories(mediaKey).associateBy { it.episodeKey }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Could not load offline watch progress", error)
                }
                combine(repository.tasks, repository.pendingCompletedRemovals) { tasks, _ -> tasks }
                    .collect(::refreshEpisodes)
            }
        }
    }

    private fun refreshEpisodes(tasks: List<DownloadTask>) {
        val entries = tasks.filter { it.metadata?.detail?.mediaKey == mediaKey }
            .mapNotNull(DownloadTask::completedLibraryDownload)
        val film = downloadFilms(entries, repository::filmSnapshot).singleOrNull()
        completed = film?.completed.orEmpty()
        if (film != null && binding.collectionTitle.text != film.detail.title) {
            binding.collectionTitle.text = film.detail.title
        }
        binding.collectionSummary.isVisible = completed.isNotEmpty()
        binding.collectionSummary.text = getString(R.string.download_library_summary, completed.size,
            Formatter.formatShortFileSize(this, film?.totalBytes ?: 0))
        binding.emptyEpisodes.isVisible = completed.isEmpty()
        if (completed.isEmpty()) editing = false
        render()
    }

    private fun selectableIds(): Set<String> =
        completed.mapNotNullTo(linkedSetOf()) { it.id.takeUnless(repository.pendingCompletedRemovals.value::contains) }

    private fun render() {
        val available = selectableIds()
        selected.retainAll(available)
        exitEdit.isEnabled = editing
        binding.editButton.isVisible = available.isNotEmpty() || editing
        binding.editButton.setText(if (editing) R.string.download_done else R.string.download_edit)
        binding.editDivider.isVisible = editing
        binding.editActions.renderSelection(editing, selected.size, available.size,
            if (selected.isEmpty()) R.string.download_delete else R.string.download_library_delete_count)
        adapter.submitList(completed.map { item ->
            val history = histories[item.episode.episodeKey]
            DownloadCollectionRow(item, history?.let { watchPercentage(it.progressMs, it.durationMs) },
                editing, item.id in selected, item.id !in available)
        })
    }

    private fun clickEpisode(id: String) {
        if (id !in selectableIds()) return
        if (editing) {
            if (!selected.add(id)) selected.remove(id)
            render()
        } else if (repository.playableDownload(id) != null) {
            startActivity(VideoPlayerActivity.offlineIntent(this, id, mediaKey))
        }
    }

    private fun longPressEpisode(id: String): Boolean {
        if (editing || id !in selectableIds()) return false
        editing = true
        selected.add(id)
        render()
        return true
    }

    private fun setEditing(enabled: Boolean) {
        editing = enabled
        selected.clear()
        render()
    }

    private fun confirmRemoval() {
        val ids = selected.toList()
        if (ids.isEmpty()) return
        showDestructiveConfirmation(
            R.string.download_library_delete_title,
            getString(R.string.download_library_delete_confirmation, ids.size),
            R.string.download_delete,
        ) { removeEpisodes(ids) }
    }

    private fun removeEpisodes(ids: List<String>) {
        val removal = repository.removeCompleted(ids)
        setEditing(false)
        lifecycleScope.launch {
            if (!removal.await() && !isFinishing) showFailure()
        }
    }

    private fun showFailure() {
        Toast.makeText(this, R.string.download_operation_failed, Toast.LENGTH_LONG).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_EDITING, editing)
        outState.putStringArrayList(STATE_SELECTED, ArrayList(selected))
    }

    companion object {
        private const val TAG = "DownloadCollection"
        private const val EXTRA_KEY = "collectionKey"
        private const val EXTRA_TITLE = "collectionTitle"
        private const val STATE_EDITING = "editing"
        private const val STATE_SELECTED = "selected"

        internal fun intent(context: Context, detail: VideoDetail): Intent =
            Intent(context, DownloadCollectionActivity::class.java)
                .putExtra(EXTRA_KEY, detail.mediaKey)
                .putExtra(EXTRA_TITLE, detail.title)
    }
}
