package com.aiyifan.app.feature.video

import android.app.Dialog
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.anime.AnimeHttpException
import com.aiyifan.app.core.data.anime.AnimeLineKey
import com.aiyifan.app.core.data.anime.AnimePlaybackLine
import com.aiyifan.app.core.data.anime.AnimePlaybackSources
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.ui.AppBottomSheetDialog
import com.aiyifan.app.databinding.ItemAnimePlaybackSourceBinding
import com.aiyifan.app.databinding.SheetAnimePlaybackSourcesBinding
import com.aiyifan.app.feature.anime.confirmAnimeSourceUpdate
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jsoup.HttpStatusException

internal class AnimePlaybackSourceSheet(
    private val activity: AppCompatActivity,
    private val sources: AnimePlaybackSources,
    private val queryFor: suspend (VideoDetail, Episode) -> AnimeSourceQuery?,
    private val onAutomatic: () -> Unit,
    private val onLine: (Episode, AnimePlaybackLine) -> Unit,
    private val onUpdated: () -> Unit,
    private val onDismissed: () -> Unit,
    private val sidePanel: PlayerSidePanel? = null,
    private val present: (Dialog) -> Unit = Dialog::show,
) {
    private val dialog = sidePanel ?: AppBottomSheetDialog(activity)
    private val inflater = LayoutInflater.from(dialog.context)
    private val binding = SheetAnimePlaybackSourcesBinding.inflate(inflater)
    private var loadJob: Job? = null
    private var activeLine: AnimeLineKey? = null
    private val lineButtons = mutableMapOf<AnimeLineKey, MaterialButton>()

    init {
        ViewCompat.setAccessibilityHeading(binding.sourceTitle, true)
        val closed = {
            loadJob?.cancel()
            onDismissed()
        }
        if (dialog is AppBottomSheetDialog) {
            dialog.setAppSheetContent(binding.root)
            dialog.setOnDismissListener { closed() }
        } else {
            binding.sourceHandle.isVisible = false
            binding.root.updatePadding(top = binding.root.paddingLeft)
            binding.sourceHeader.orientation = LinearLayout.VERTICAL
            binding.sourceHeader.gravity = Gravity.START
            binding.sourceTitle.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            dialog.setContentView(binding.root)
            (dialog as PlayerSidePanel).addOnClosed(closed)
        }
        binding.automaticSource.setOnClickListener {
            dialog.dismiss()
            onAutomatic()
        }
        binding.updateSources.setOnClickListener {
            activity.confirmAnimeSourceUpdate(onUpdated)
        }
    }

    fun show() = present(dialog)

    fun dismiss() {
        if (sidePanel != null) sidePanel.dismissImmediately()
        else (dialog as AppBottomSheetDialog).dismissImmediately()
    }

    fun highlight(line: AnimeLineKey?) {
        if (activeLine == line) return
        lineButtons[activeLine]?.isChecked = false
        activeLine = line
        lineButtons[line]?.isChecked = true
    }

    fun load(detail: VideoDetail?, episode: Episode?) {
        loadJob?.cancel()
        binding.sourceRows.removeAllViews()
        lineButtons.clear()
        binding.sourceStatus.isVisible = true
        binding.sourceStatus.setText(R.string.anime_source_loading_lines)
        loadJob = activity.lifecycleScope.launch {
            val query = if (detail != null && episode != null) queryFor(detail, episode) else null
            val sites = try {
                if (query == null) sources.sites() else query.sites.await()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                binding.sourceStatus.setText(R.string.anime_source_missing)
                return@launch
            }
            binding.sourceStatus.isVisible = false
            sites.forEach { site ->
                val row = ItemAnimePlaybackSourceBinding.inflate(inflater, binding.sourceRows, true)
                row.siteName.text = site.name
                site.iconUrl?.let { url ->
                    Glide.with(activity).load(url)
                        .placeholder(R.drawable.ic_anime_playback_site)
                        .error(R.drawable.ic_anime_playback_site)
                        .into(row.siteIcon)
                }
                if (query == null || episode == null) {
                    showStatus(row.sourceLines, R.string.anime_source_waiting_for_episode)
                    return@forEach
                }
                showStatus(row.sourceLines, R.string.anime_source_loading_lines)
                launch {
                    val lines = try {
                        val results = query.siteResults.first { it == null || site.id in it }
                            ?: return@launch
                        results.getValue(site.id).getOrThrow()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        val status = when (error) {
                            is AnimeHttpException -> error.status
                            is HttpStatusException -> error.statusCode
                            else -> null
                        }
                        showStatus(row.sourceLines, if (status in RESTRICTED_STATUSES) {
                            R.string.anime_source_access_restricted
                        } else R.string.anime_source_site_request_failed)
                        return@launch
                    }
                    if (lines.isEmpty()) {
                        showStatus(row.sourceLines, R.string.anime_source_episode_missing)
                    } else {
                        row.sourceLines.removeAllViews()
                        lines.forEach { line -> addLine(row.sourceLines, site.name, episode, line) }
                    }
                }
            }
        }
    }

    private fun addLine(parent: ViewGroup, site: String, episode: Episode, line: AnimePlaybackLine) {
        val button = inflater.inflate(R.layout.item_anime_playback_line, parent, false) as MaterialButton
        val name = line.key.channel ?: activity.getString(R.string.anime_source_default_line)
        button.text = name
        button.contentDescription = activity.getString(R.string.anime_source_active_line, site, name)
        button.isChecked = line.key == activeLine
        button.setOnClickListener {
            dialog.dismiss()
            onLine(episode, line)
        }
        lineButtons[line.key] = button
        parent.addView(button)
    }

    private fun showStatus(parent: ViewGroup, message: Int) {
        parent.removeAllViews()
        parent.addView(TextView(dialog.context).apply {
            setText(message)
            setTextColor(context.getColor(if (message == R.string.anime_source_access_restricted) {
                R.color.destructive_text
            } else R.color.text_secondary))
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
        })
    }

    private companion object {
        val RESTRICTED_STATUSES = setOf(401, 403, 429, 451)
    }
}
