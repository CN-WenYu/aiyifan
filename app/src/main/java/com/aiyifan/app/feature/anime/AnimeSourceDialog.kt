package com.aiyifan.app.feature.anime

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.BANGUMI_SOURCE_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun AppCompatActivity.showAnimeSources(
    currentId: String,
    includeBangumi: Boolean,
    onUpdated: () -> Unit,
    onSelect: (String, String) -> Unit,
) {
    lifecycleScope.launch {
        val sources = AppGraph.animeSources.available().map { it.id to it.name }
        val choices = if (includeBangumi) listOf(BANGUMI_SOURCE_ID to getString(R.string.anime_source_bangumi)) + sources else sources
        if (isFinishing || isDestroyed) return@launch
        val dialog = AlertDialog.Builder(this@showAnimeSources)
            .setTitle(R.string.anime_source_picker)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.anime_source_update) { _, _ ->
                confirmAnimeSourceUpdate {
                    onUpdated()
                    showAnimeSources(currentId, includeBangumi, onUpdated, onSelect)
                }
            }
        if (choices.isEmpty()) {
            dialog.setMessage(R.string.anime_source_missing)
        } else {
            dialog.setSingleChoiceItems(choices.map { it.second }.toTypedArray(), choices.indexOfFirst { it.first == currentId }) { window, which ->
                window.dismiss()
                val (id, name) = choices[which]
                onSelect(id, name)
            }
        }
        dialog.showWithReadableActions()
    }
}

internal fun AppCompatActivity.confirmAnimeSourceUpdate(onUpdated: () -> Unit) {
    AlertDialog.Builder(this)
        .setTitle(R.string.anime_source_update)
        .setMessage(R.string.anime_source_update_message)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.anime_source_update_confirm) { _, _ ->
            lifecycleScope.launch {
                val progress = AlertDialog.Builder(this@confirmAnimeSourceUpdate)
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
        .showWithReadableActions()
}

private fun AlertDialog.Builder.showWithReadableActions() {
    val dialog = show()
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(context.getColor(R.color.text_secondary))
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(context.getColor(R.color.accent))
    dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(context.getColor(R.color.accent))
}
