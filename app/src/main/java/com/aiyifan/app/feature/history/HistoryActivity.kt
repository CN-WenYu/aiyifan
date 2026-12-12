package com.aiyifan.app.feature.history

import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.feature.startup.StartupActivity

import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.aiyifan.app.R
import com.aiyifan.app.BuildConfig
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.ShortDramaDiscovery
import com.aiyifan.app.core.data.anime.isAnimeKey
import com.aiyifan.app.core.model.WatchHistory
import com.aiyifan.app.core.ui.showDestructiveConfirmation
import com.aiyifan.app.core.ui.catalogChip
import com.aiyifan.app.core.ui.applySystemBarsPadding
import com.aiyifan.app.core.ui.setupEdgeToEdge
import com.aiyifan.app.databinding.ActivitySimpleListBinding
import com.aiyifan.app.feature.video.VideoPlayerActivity

class HistoryActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySimpleListBinding
    private lateinit var adapter: WatchHistoryAdapter
    private lateinit var selectionBar: LinearLayout
    private var selection: MutableSet<String>? = null
    private var items = emptyList<WatchHistory>()
    private var allItems = emptyList<WatchHistory>()
    private lateinit var scopeBar: LinearLayout
    private var scope = Scope.ALL
    private var historyJob: Job? = null
    private var removeListener: (() -> Unit)? = null
    private val repository get() = AppGraph.catalogRepository
    private val selectionBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { selection = null; render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (StartupSession.mode != AppMode.ONLINE) {
            super.onCreate(null)
            StartupActivity.restart(this)
            return
        }
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()
        binding = ActivitySimpleListBinding.inflate(layoutInflater)
        scope = (savedInstanceState?.getString(SCOPE) ?: intent.getStringExtra(SCOPE))
            ?.let { name -> Scope.entries.firstOrNull { it.name == name } } ?: Scope.ALL
        setContentView(binding.root)
        binding.root.applySystemBarsPadding(left = true, right = true, bottom = true)
        binding.topBar.applySystemBarsPadding(top = true, growHeight = true)
        binding.backButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.actionButton.setOnClickListener {
            if (selection == null) confirmClear() else confirmDelete(selection.orEmpty().toSet())
        }
        adapter = WatchHistoryAdapter(
            onOpen = { startActivity(VideoPlayerActivity.intent(this, it.mediaKey, autoPlayAnime = it.mediaKey.isAnimeKey())) },
            onSelect = ::toggleSelection,
            onDelete = { confirmDelete(setOf(it.mediaKey)) },
        )
        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter
        selectionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun addAction(label: Int, action: () -> Unit) {
            selectionBar.addView(TextView(this).apply {
                setText(label)
                setTextColor(getColor(R.color.accent))
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, (48 * resources.displayMetrics.density).toInt(), 1f)
                setOnClickListener { action() }
            })
        }
        addAction(R.string.history_select_all) { selection = items.map { it.mediaKey }.toMutableSet(); render() }
        addAction(R.string.history_cancel_selection) { selection = null; render() }
        val container = binding.topBar.parent as LinearLayout
        scopeBar = LinearLayout(this)
        scopeBar.setPadding(resources.getDimensionPixelSize(R.dimen.dp_16), 0, 0, 0)
        Scope.entries.filter { it != Scope.ANIME || BuildConfig.ANIME_ENABLED }.forEach { option ->
            scopeBar.addView(catalogChip(getString(option.label)) {
                scope = option
                applyScope()
                render()
            }.apply { tag = option })
        }
        container.addView(scopeBar, 1)
        container.addView(selectionBar, 2)
        savedInstanceState?.getStringArrayList("selection")?.let { selection = it.toMutableSet() }
    }

    override fun onStart() {
        super.onStart()
        if (!::binding.isInitialized) return
        removeListener = repository.addHistoryListener { runOnUiThread { if (removeListener != null) loadHistory() } }
        loadHistory()
    }

    private fun loadHistory() {
        historyJob?.cancel()
        historyJob = lifecycleScope.launch {
            allItems = repository.getHistory()
            applyScope()
            render()
        }
    }

    override fun onStop() {
        historyJob?.cancel()
        removeListener?.invoke()
        removeListener = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(SCOPE, scope.name)
        selection?.let { outState.putStringArrayList("selection", ArrayList(it)) }
        super.onSaveInstanceState(outState)
    }

    private fun toggleSelection(record: WatchHistory) {
        val selected = selection ?: mutableSetOf<String>().also { selection = it }
        if (!selected.add(record.mediaKey)) selected.remove(record.mediaKey)
        render()
    }

    private fun confirmDelete(keys: Set<String>) {
        if (keys.isEmpty()) return
        showDestructiveConfirmation(R.string.history_delete_title, getString(R.string.history_delete_confirmation, keys.size),
            R.string.history_delete) {
            selection = null
            repository.removeHistory(keys)
            render()
        }
    }

    private fun confirmClear() {
        val scopedKeys = items.map(WatchHistory::mediaKey).toSet().takeIf { scope != Scope.ALL }
        val message = if (scopedKeys == null) R.string.history_clear_confirmation else R.string.catalog_history_clear_visible
        showDestructiveConfirmation(R.string.history_clear_title, getString(message),
            R.string.history_clear) {
            if (scopedKeys == null) repository.clearHistory() else repository.removeHistory(scopedKeys)
            render()
        }
    }

    private fun applyScope() {
        items = when (scope) {
            Scope.ALL -> allItems
            Scope.SHORT_DRAMA -> allItems.filter { ShortDramaDiscovery.contains(this, it.mediaKey) }
            Scope.ANIME -> allItems.filter { it.mediaKey.isAnimeKey() }
        }
    }

    private fun render() {
        selection?.retainAll(items.map { it.mediaKey }.toSet())
        if (items.isEmpty()) selection = null
        adapter.submitList(items)
        adapter.showSelection(selection)
        selectionBar.isVisible = selection != null
        scopeBar.isVisible = selection == null
        for (index in 0 until scopeBar.childCount) {
            scopeBar.getChildAt(index).apply { isSelected = tag == scope }
        }
        if (selection != null && !selectionBack.isEnabled) {
            selectionBack.isEnabled = true
            onBackPressedDispatcher.addCallback(this, selectionBack)
        } else if (selection == null && selectionBack.isEnabled) {
            selectionBack.remove()
            selectionBack.isEnabled = false
        }
        binding.title.text = selection?.let { getString(R.string.history_selected_count, it.size) }
            ?: getString(R.string.hardcoded_text_039)
        binding.actionButton.setText(if (selection == null) R.string.history_clear else R.string.history_delete)
        binding.actionButton.isEnabled = if (selection == null) items.isNotEmpty() else selection!!.isNotEmpty()
        binding.actionButton.alpha = if (binding.actionButton.isEnabled) 1f else 0.4f
        binding.emptyView.isVisible = items.isEmpty()
        binding.emptyView.setText(R.string.history_empty)
    }

    private enum class Scope(val label: Int) {
        ALL(R.string.catalog_all),
        SHORT_DRAMA(R.string.tab_short_drama),
        ANIME(R.string.anime_entry),
    }

    companion object {
        private const val SCOPE = "history_scope"
        internal fun forAnime(context: Context) = scoped(context, Scope.ANIME)
        internal fun forShortDrama(context: Context) = scoped(context, Scope.SHORT_DRAMA)

        private fun scoped(context: Context, scope: Scope) =
            Intent(context, HistoryActivity::class.java).putExtra(SCOPE, scope.name)
    }
}
