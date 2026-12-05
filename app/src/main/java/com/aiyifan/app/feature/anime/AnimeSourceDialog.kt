package com.aiyifan.app.feature.anime

import android.view.LayoutInflater
import android.widget.RadioButton
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.BANGUMI_SOURCE_ID
import com.aiyifan.app.core.ui.createAppBottomSheet
import com.aiyifan.app.core.ui.setAppSheetContent
import com.aiyifan.app.databinding.SheetAnimeSourceBinding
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

        // 复用详情页/下载弹窗同一套底部弹层，而不是系统 AlertDialog：
        // 后者是亮色底 + 全大写英文按钮，和深色页面割裂。
        val sheet = createAppBottomSheet()
        val binding = SheetAnimeSourceBinding.inflate(LayoutInflater.from(sheet.context))
        binding.title.setText(R.string.anime_source_picker)
        ViewCompat.setAccessibilityHeading(binding.title, true)
        // 副标题写当前选中项，用户不用扫列表就知道现在用的是哪个源。
        // 没有可用片源时留给下面的空态提示，避免同一句话在弹窗里出现两遍。
        val current = choices.firstOrNull { it.first == currentId }?.second
        binding.sourceSubtitle.isVisible = current != null
        binding.sourceSubtitle.text = current?.let { getString(R.string.anime_source_label, it) }.orEmpty()

        if (choices.isEmpty()) {
            binding.emptyHint.isVisible = true
        } else {
            val inflater = LayoutInflater.from(sheet.context)
            choices.forEachIndexed { index, (id, name) ->
                // 单选行与 item_sheet_choice 同一模板，保证和睡眠定时等弹层观感一致。
                val row = inflater.inflate(R.layout.item_sheet_choice, binding.choices, false) as RadioButton
                row.id = android.view.View.generateViewId()
                row.text = name
                binding.choices.addView(row)
                if (id == currentId) binding.choices.check(row.id)
                row.setOnClickListener {
                    sheet.dismiss()
                    onSelect(id, name)
                }
            }
        }

        // 更新片源是独立动作行，不是关闭按钮：点击先确认，避免误触。
        // 确认并更新成功后重新打开列表，用户能立刻看到新源，而不是回到空列表。
        binding.updateAction.setOnClickListener {
            sheet.dismiss()
            confirmAnimeSourceUpdate {
                onUpdated()
                showAnimeSources(currentId, includeBangumi, onUpdated, onSelect)
            }
        }
        binding.closeButton.setOnClickListener { sheet.dismiss() }

        sheet.setAppSheetContent(binding.root)
        sheet.show()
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
