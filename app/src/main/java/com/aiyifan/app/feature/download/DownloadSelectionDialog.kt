package com.aiyifan.app.feature.download

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.ui.APP_SHEET_MAX_WIDTH_DP
import com.aiyifan.app.core.ui.ChipAppearanceResolver
import com.aiyifan.app.core.ui.EpisodeAdapter
import com.aiyifan.app.core.ui.gridSpansFor
import com.aiyifan.app.core.ui.createAppBottomSheet
import com.aiyifan.app.core.ui.fitGridSpansToWidth
import com.aiyifan.app.core.ui.setAppSheetContent
import com.aiyifan.app.core.ui.setupPageSystemBars
import com.aiyifan.app.databinding.SheetDownloadSelectionBinding
import com.aiyifan.app.databinding.ItemDownloadEpisodeBinding
import com.aiyifan.app.databinding.ItemDownloadEpisodeRowBinding
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object DownloadSelectionDialog {
    fun show(activity: AppCompatActivity, detail: VideoDetail): BottomSheetDialog? {
        if (detail.episodes.isEmpty()) return null
        return SelectionSheet(activity, detail).show()
    }

    private enum class Stage { SELECT, PREPARING, RESULT }

    private class SelectionSheet(private val activity: AppCompatActivity, private val detail: VideoDetail) {
        val repository = AppGraph.downloadRepository
        private val dialog = activity.createAppBottomSheet()
        private val binding = SheetDownloadSelectionBinding.inflate(LayoutInflater.from(dialog.context))
        private val selected = linkedSetOf<String>()
        private var existing = emptyMap<String, Int>()
        private var loaded = false
        private var stage = Stage.SELECT
        private var waitingIds = emptySet<String>()
        private var preparation: Job? = null
        private var observation: Job? = null
        private val adapter = EpisodeGridAdapter(detail.episodes) { key ->
            if (!selected.add(key)) selected.remove(key)
            renderSelection()
        }
        private val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { dialog.dismiss() }
        }

        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        fun show(): BottomSheetDialog {
            dialog.setAppSheetContent(binding.root)
            val windowHeight = activity.window.decorView.height.takeIf { it > 0 }
                ?: activity.resources.displayMetrics.heightPixels
            val landscape = activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val maxHeight = (windowHeight * if (landscape) 0.9f else 0.72f).toInt()
            val rows = selectionRowCount()
            // 列表按行数给确定高度，容器整体再随内容收缩。
            // 行数要按列数折算：选集是网格，`size` 是格子数而不是行数。
            // 之前直接乘 size，单集电影只留一行高度，格子被底部栏截断。
            val spans = if (detail.hasTitledEpisodes) 1 else selectionSpans()
            val gridRows = (rows + spans - 1) / spans
            val rowHeight = if (detail.hasTitledEpisodes) {
                // 单列条目按两行标题兜底：实测 48dp 行高，长标题会换行。
                dpToPx(48) + dpToPx(6)
            } else {
                rowHeightPx()
            }
            val bodyHeight = (gridRows * rowHeight + dpToPx(8))
                .coerceAtMost((maxHeight * 0.6f).toInt())
                .coerceAtLeast(rowHeight)
            binding.sheetBody.layoutParams = binding.sheetBody.layoutParams.apply {
                height = bodyHeight
                // body 原本是 0dp + weight=1，给了确定高度后要把 weight 清零，否则会和它分摊剩余空间。
                if (this is LinearLayout.LayoutParams) weight = 0f
            }
            binding.root.layoutParams = binding.root.layoutParams.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }

            binding.videoTitle.text = detail.title
            binding.episodeCount.text = activity.getString(R.string.download_episode_count, detail.episodes.size)
            binding.episodes.adapter = adapter
            applyEpisodeLayout()
            binding.episodes.itemAnimator = null
            binding.closeButton.setOnClickListener { dialog.dismiss() }
            binding.selectAllButton.setOnClickListener {
                val available = detail.episodes.map { it.episodeKey }.filter { it !in existing }
                if (selected.containsAll(available)) selected.clear() else selected.addAll(available)
                renderSelection()
            }
            binding.primaryButton.setOnClickListener {
                when (stage) {
                    Stage.SELECT -> if (selected.isNotEmpty()) prepare()
                    Stage.PREPARING -> preparation?.cancel()
                    Stage.RESULT -> {
                        dialog.dismiss()
                        if (waitingIds.isEmpty()) activity.startActivity(Intent(activity, DownloadsActivity::class.java))
                    }
                }
            }
            binding.secondaryButton.setOnClickListener {
                if (stage == Stage.RESULT && waitingIds.isNotEmpty()) {
                    activity.bindDownloadConsent(binding, dialog, waitingIds) { once ->
                        if (once) repository.allowOnce(waitingIds)
                        if (repository.mobileDataAllowed || once) activity.startActivity(Intent(activity, DownloadsActivity::class.java))
                    }
                } else dialog.dismiss()
            }
            dialog.setOnDismissListener {
                observation?.cancel()
                preparation?.cancel()
                activity.lifecycle.removeObserver(observer)
            }
            activity.lifecycle.addObserver(observer)
            renderSelection()
            dialog.show()
            dialog.window?.setupPageSystemBars()
            observation = activity.lifecycleScope.launch {
                try {
                    repository.awaitLoaded()
                    loaded = true
                    repository.tasks.collect { tasks ->
                        existing = tasks.filter { it.metadata?.detail?.mediaKey == detail.mediaKey }
                            .associate { task -> task.metadata!!.episode.episodeKey to
                                if (task.download.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED)
                                    R.string.download_completed else R.string.download_episode_added }
                        selected.removeAll(existing.keys)
                        if (stage == Stage.SELECT) renderSelection()
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    binding.selectionSummary.setText(R.string.download_operation_failed)
                }
            }
            return dialog
        }

        private fun renderSelection() {
            binding.selectionSummary.text = when {
                !loaded -> activity.getString(R.string.download_sheet_loading)
                selected.isEmpty() -> activity.getString(R.string.download_selection_empty)
                else -> activity.getString(R.string.download_selection_count, selected.size)
            }
            binding.networkHint.text = if (repository.mobileDataAllowed) activity.getString(R.string.download_sheet_mobile_hint)
                else activity.getString(R.string.download_sheet_wifi_hint, repository.parallelDownloads)
            binding.primaryButton.isEnabled = loaded && selected.isNotEmpty()
            binding.primaryButton.text = if (selected.isEmpty()) activity.getString(R.string.download_start)
                else activity.getString(R.string.download_start_count, selected.size)
            val availableCount = detail.episodes.count { it.episodeKey !in existing }
            binding.selectAllButton.isEnabled = loaded && availableCount > 0
            binding.selectAllButton.setText(if (selected.size == availableCount && availableCount > 0)
                R.string.download_deselect_all else R.string.download_select_all)
            adapter.submitState(selected, existing, loaded)
        }

        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        private fun prepare() {
            val keys = detail.episodes.map { it.episodeKey }.filter { it in selected }
            val episodes = detail.episodes.associateBy { it.episodeKey }
            val reports = mutableListOf<DownloadPreparation>()
            stage = Stage.PREPARING
            binding.episodes.isVisible = false
            binding.selectionToolbar.isVisible = false
            binding.statusScroll.isVisible = true
            // The preparing stage carries its own title in the status block, so the header would be empty.
            binding.sheetHeader.isVisible = false
            binding.sheetBody.layoutParams = (binding.sheetBody.layoutParams as LinearLayout.LayoutParams).apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
            }
            binding.selectionSummary.isVisible = false
            binding.networkHint.isVisible = false
            binding.statusTitle.text = activity.getString(R.string.download_preparing, 0, keys.size)
            binding.statusMessage.setText(R.string.download_preparation_hint)
            binding.primaryButton.setText(R.string.download_cancel_preparation)
            // Cancelling stops the loop before the next episode; the one already enqueueing completes.
            binding.primaryButton.isEnabled = true
            requestNotificationOnce(activity)
            preparation = activity.lifecycleScope.launch {
                try {
                    // Each accepted episode is persisted even if the sheet closes, but the batch itself
                    // stays cancellable so "cancel remaining" can stop before the next enqueue.
                    DownloadBatch.prepare(keys, { it in existing }, { key ->
                        withContext(NonCancellable) { repository.enqueue(detail, episodes.getValue(key)) }
                    }, { report ->
                        reports += report
                        binding.statusTitle.text = activity.getString(R.string.download_preparing, reports.size, keys.size)
                        // Anime sources resolve one stream per request, so say what is running now.
                        binding.statusMessage.text = episodes[report.id]?.episodeTitle
                            ?.let { activity.getString(R.string.download_preparing_episode, it) }
                    })
                } finally {
                    if (dialog.isShowing && activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                        stage = Stage.RESULT
                        waitingIds = reports.filter { it.status == PreparationStatus.ADDED }
                            .map { com.aiyifan.app.core.download.downloadId(detail.mediaKey, it.id) }
                            .filter { repository.get(it)?.download?.stopReason == com.aiyifan.app.core.download.STOP_REASON_WIFI }
                            .toSet()
                        val waitingForWifi = waitingIds.isNotEmpty()
                        binding.preparationProgress.isVisible = false
                        // The header carries the result title; only the preparing stage hides it.
                        binding.sheetHeader.isVisible = true
                        binding.sheetTitle.setText(R.string.download_sheet_result)
                        val failedReports = reports.filter { it.status == PreparationStatus.FAILED }
                        val addedReports = reports.filter { it.status == PreparationStatus.ADDED }
                        val existingReports = reports.filter { it.status == PreparationStatus.EXISTING }

                        // 结果态：标题已由 sheetTitle 承担，再来一行同样的标题就是重复。
                        // 保留一个「等待 Wi-Fi」的特殊说明，其余情况交给下面的计数块。
                        binding.statusTitle.isVisible = waitingForWifi
                        binding.statusTitle.text = activity.getString(
                            R.string.download_added_waiting_wifi,
                            waitingIds.size,
                        )
                        // 先给结论：三个并列计数；失败为 0 时仍占位，避免布局跳动。
                        binding.resultCounts.isVisible = true
                        binding.countAddedLabel.text =
                            activity.getString(R.string.download_result_count_added, addedReports.size)
                        binding.countFailedLabel.text =
                            activity.getString(R.string.download_result_count_failed, failedReports.size)
                        binding.countExistingLabel.text =
                            activity.getString(R.string.download_result_count_existing, existingReports.size)
                        binding.countFailedLabel.setTextColor(
                            ContextCompat.getColor(
                                activity,
                                if (failedReports.isEmpty()) R.color.text_secondary else R.color.destructive_text,
                            ),
                        )

                        binding.statusMessage.text = when {
                            reports.size < keys.size ->
                                activity.getString(R.string.download_sheet_not_prepared, keys.size - reports.size)
                            failedReports.isEmpty() -> activity.getString(R.string.download_sheet_result_hint)
                            else -> activity.getString(R.string.download_result_failed_hint)
                        }
                        binding.statusMessage.isVisible = true

                        renderResultGroups(addedReports, failedReports, episodes)
                        binding.selectionSummary.isVisible = false
                        binding.networkHint.isVisible = false
                        // The result already lists every episode; showing the selection grid as well
                        // would stack two scroll areas in one sheet.
                        binding.episodes.isVisible = false
                        binding.primaryButton.isEnabled = true
                        binding.primaryButton.setText(if (waitingForWifi) R.string.download_sheet_acknowledge else R.string.download_view_tasks)
                        binding.secondaryButton.setText(if (waitingForWifi) R.string.download_sheet_allow_mobile else R.string.download_sheet_acknowledge)
                        binding.secondaryButton.isVisible = true
                        binding.root.layoutParams = binding.root.layoutParams.apply {
                            height = ViewGroup.LayoutParams.WRAP_CONTENT
                        }
                    }
                }
            }
        }

        /**
         * 选集形态与详情页保持同一套规则：有剧名用单列，只有序号用网格。
         *
         * 注意 `GridLayoutManager` 是 `LinearLayoutManager` 的子类，
         * 所以判断单列不能写 `!is LinearLayoutManager`，要比较具体类型。
         */
        private fun applyEpisodeLayout() {
            val titled = detail.hasTitledEpisodes
            adapter.setTitled(titled)
            val recycler = binding.episodes
            if (titled) {
                if (recycler.layoutManager?.javaClass != LinearLayoutManager::class.java) {
                    recycler.layoutManager = LinearLayoutManager(activity)
                }
            } else {
                val spans = selectionSpans()
                val grid = recycler.layoutManager as? GridLayoutManager
                    ?: GridLayoutManager(activity, spans).also { recycler.layoutManager = it }
                if (grid.spanCount != spans) grid.spanCount = spans
                // 弹窗在平板上限宽 640dp，比窗口窄得多：列数必须按列表真实宽度换，
                // 不能按整屏宽度。横屏时整屏 1280dp 会算出 6 列，塞进 640dp 的弹窗后每格只剩一半宽。
                recycler.fitGridSpansToWidth(
                    grid,
                    R.dimen.episode_cell_min_width,
                    minSpans = 2,
                    maxSpans = 6,
                )
            }
        }

        /** 首帧（列表尚未测量）时的列数估计；后续由 fitGridSpansToWidth 按真实宽度校正。 */
        private fun selectionSpans(): Int {
            val fontScale = activity.resources.configuration.fontScale.coerceIn(1f, 1.5f)
            val sheetWidth = minOf(
                activity.resources.displayMetrics.widthPixels,
                (APP_SHEET_MAX_WIDTH_DP * activity.resources.displayMetrics.density).toInt(),
            )
            val minWidth = (activity.resources.getDimensionPixelSize(R.dimen.episode_cell_min_width) * fontScale).toInt()
            return gridSpansFor(sheetWidth - dpToPx(40), minWidth, minSpans = 2, maxSpans = 6)
        }

        private fun dpToPx(dp: Int): Int =
            (dp * activity.resources.displayMetrics.density).toInt()

        /**
         * 网格条目的实际高度：直接用 `episode_cell_height`，和 item_download_episode.xml 同源。
         *
         * 之前手写 36dp，比格子真实的 56dp 矮了约 50px，body 按 36dp 算出来装不下，
         * 格子底部就被底部栏裁掉——单集电影「只露出一半」就是这么来的。
         */
        private fun rowHeightPx(): Int =
            activity.resources.getDimensionPixelSize(R.dimen.episode_cell_height) + dpToPx(8)

        private companion object {
            /** 已下载行整体压暗，与可选行拉开差距；仍保持可读。 */
            const val DOWNLOADED_ALPHA = 0.55f
        }

        /** 选择阶段的条目数：如果有筛选，这里要跟着筛选走，而不是全部集数。 */
        private fun selectionRowCount(): Int = detail.episodes.size

        /**
         * 结果明细按结果分组渲染：先「已加入队列」，再「未添加」。
         *
         * 失败项单独成组而不是混在成功项里，用户扫一眼就知道哪几集需要重试。
         */
        private fun renderResultGroups(
            added: List<DownloadPreparation>,
            failed: List<DownloadPreparation>,
            episodes: Map<String, Episode>,
        ) {
            val container = binding.resultList
            container.removeAllViews()

            fun addGroup(titleRes: Int, isFailed: Boolean) {
                val group = LayoutInflater.from(activity).inflate(R.layout.item_download_result_group, container, false) as TextView
                group.setText(titleRes)
                if (isFailed) group.setTextColor(ContextCompat.getColor(activity, R.color.destructive_text))
                container.addView(group)
            }

            fun addRow(report: DownloadPreparation, isFailed: Boolean) {
                val row = LayoutInflater.from(activity).inflate(R.layout.item_download_result_row, container, false)
                val episode = episodes[report.id]
                // 结果明细的顺序跟随详情里的集序，集号才能和选集区对得上。
                val position = detail.episodes.indexOfFirst { it.episodeKey == report.id }.takeIf { it >= 0 }
                row.findViewById<TextView>(R.id.resultNumber).text =
                    episode?.let { EpisodeAdapter.episodeNumberLabel(it, position) }.orEmpty()
                row.findViewById<TextView>(R.id.resultTitle).text =
                    episode?.let(EpisodeAdapter::episodeTitleLabel) ?: report.id
                val state = row.findViewById<TextView>(R.id.resultState)
                if (isFailed) {
                    state.setText(R.string.download_result_state_failed)
                    state.setTextColor(ContextCompat.getColor(activity, R.color.destructive_text))
                } else {
                    state.setText(R.string.download_result_state_added)
                }
                container.addView(row)
            }

            if (added.isNotEmpty()) {
                addGroup(R.string.download_result_group_added, isFailed = false)
                added.forEach { addRow(it, isFailed = false) }
            }
            if (failed.isNotEmpty()) {
                addGroup(R.string.download_result_group_failed, isFailed = true)
                failed.forEach { addRow(it, isFailed = true) }
            }
            container.isVisible = added.isNotEmpty() || failed.isNotEmpty()
        }
    }

    private fun preparationError(activity: AppCompatActivity, error: Exception?): String {
        // Only display our own fixed messages, never a remote exception that might contain a signed URL.
        val safeMessages = listOf(R.string.download_error_source, R.string.download_error_format,
            R.string.download_error_live, R.string.download_error_drm, R.string.download_error_tracks,
            R.string.download_error_prepare).map(activity::getString)
        return error?.message?.takeIf { it in safeMessages }
            ?: if (error is java.io.IOException) activity.getString(com.aiyifan.app.core.download.DownloadFailure.from(error).messageRes)
            else activity.getString(R.string.download_error_prepare)
    }

    private fun requestNotificationOnce(activity: AppCompatActivity) {
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(activity,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val preferences = activity.getSharedPreferences("download_ui", android.content.Context.MODE_PRIVATE)
        if (!preferences.getBoolean("notification_requested", false)) {
            preferences.edit().putBoolean("notification_requested", true).apply()
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7303)
        } else {
            Toast.makeText(activity, R.string.download_notification_permission_hint, Toast.LENGTH_SHORT).show()
        }
    }
}
