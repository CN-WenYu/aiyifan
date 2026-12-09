package com.aiyifan.app.feature.anime

import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.AnimeSourceConfig
import com.aiyifan.app.core.data.anime.BANGUMI_SOURCE_ID
import com.aiyifan.app.core.ui.AppBottomSheetDialog
import com.aiyifan.app.core.ui.appAlertDialog
import com.aiyifan.app.databinding.ItemAnimePlaybackSourceBinding
import com.aiyifan.app.databinding.SheetAnimePlaybackSourcesBinding
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal fun AppCompatActivity.showAnimeSources(
    currentId: StateFlow<String>,
    onUpdated: () -> Unit,
    onSelect: (String, String) -> Unit,
) {
    lifecycleScope.launch {
        val sources = AppGraph.animeSources.available()
        if (isFinishing || isDestroyed) return@launch

        val sheet = AppBottomSheetDialog(this@showAnimeSources)
        val inflater = LayoutInflater.from(sheet.context)
        val binding = SheetAnimePlaybackSourcesBinding.inflate(inflater)
        ViewCompat.setAccessibilityHeading(binding.sourceTitle, true)
        binding.automaticSource.isVisible = false
        binding.sourceStatus.isVisible = false

        val buttons = mutableMapOf<String, MaterialButton>()
        fun addSource(id: String, name: String, iconUrl: String? = null) {
            val row = ItemAnimePlaybackSourceBinding.inflate(inflater, binding.sourceRows, true)
            row.bindAnimeSourceSite(name, iconUrl)
            val button = inflater.inflate(R.layout.item_anime_playback_line, row.sourceLines, false) as MaterialButton
            button.contentDescription = getString(R.string.anime_search_source_select_description, name)
            button.setOnClickListener { sheet.dismissAfter { onSelect(id, name) } }
            row.sourceLines.addView(button)
            buttons[id] = button
        }

        fun highlight(selectedId: String) {
            buttons.forEach { (id, button) ->
                val selected = id == selectedId
                button.isChecked = selected
                button.setText(if (selected) R.string.anime_search_source_selected else R.string.anime_search_source_select)
            }
        }

        fun renderSources(installed: List<AnimeSourceConfig>) {
            binding.sourceRows.removeAllViews()
            buttons.clear()
            addSource(BANGUMI_SOURCE_ID, getString(R.string.anime_source_bangumi))
            installed.forEach { addSource(it.id, it.name, it.iconUrl) }
            highlight(currentId.value)
        }
        renderSources(sources)
        binding.updateSources.setOnClickListener {
            confirmAnimeSourceUpdate {
                onUpdated()
                lifecycleScope.launch {
                    val installed = AppGraph.animeSources.available()
                    if (sheet.isShowing) renderSources(installed)
                }
            }
        }
        sheet.setAppSheetContent(binding.root)
        val highlightJob = launch {
            currentId.collectLatest { selectedId ->
                if (selectedId in buttons) {
                    highlight(selectedId)
                } else {
                    renderSources(AppGraph.animeSources.available())
                }
            }
        }
        sheet.setOnDismissListener { highlightJob.cancel() }
        sheet.show()
    }
}

internal fun ItemAnimePlaybackSourceBinding.bindAnimeSourceSite(name: String, iconUrl: String?) {
    siteName.text = name
    if (iconUrl != null) {
        Glide.with(siteIcon).load(iconUrl)
            .placeholder(R.drawable.ic_anime_playback_site)
            .error(R.drawable.ic_anime_playback_site)
            .into(siteIcon)
    }
}

internal fun AppCompatActivity.confirmAnimeSourceUpdate(onUpdated: () -> Unit) {
    appAlertDialog()
        .setTitle(R.string.anime_source_update)
        .setMessage(R.string.anime_source_update_message)
        .setNegativeButton(R.string.confirmation_cancel, null)
        .setPositiveButton(R.string.anime_source_update_confirm) { _, _ ->
            lifecycleScope.launch {
                val progress = appAlertDialog()
                    .setMessage(R.string.anime_source_updating)
                    .show()
                val job = coroutineContext[Job]
                progress.setOnCancelListener { job?.cancel() }
                try {
                    AppGraph.animeSources.update()
                    Toast.makeText(this@confirmAnimeSourceUpdate, R.string.anime_source_update_success, Toast.LENGTH_SHORT).show()
                    progress.dismiss()
                    onUpdated()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(this@confirmAnimeSourceUpdate, R.string.anime_source_update_failed, Toast.LENGTH_LONG).show()
                } finally {
                    progress.dismiss()
                }
            }
        }
        .show()
}
