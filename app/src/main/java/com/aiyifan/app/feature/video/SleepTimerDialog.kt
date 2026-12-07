package com.aiyifan.app.feature.video

import android.app.Dialog
import android.content.Context
import android.view.ContextThemeWrapper
import android.widget.TextView
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.AppBottomSheetDialog
import com.aiyifan.app.core.ui.createOptionsSheet
import com.aiyifan.app.core.ui.setOptionsContent
import com.google.android.material.bottomsheet.BottomSheetDialog

object SleepTimerDialog {
    fun label(context: Context, state: SleepTimerState): String = when (state.option) {
        SleepTimerOption.OFF -> context.getString(R.string.sleep_timer_title)
        SleepTimerOption.END_OF_EPISODE -> context.getString(R.string.sleep_timer_end_label)
        else -> {
            val seconds = ((state.remainingMs ?: 0L) + 999L) / 1_000L
            context.getString(R.string.sleep_timer_countdown, seconds / 60L, seconds % 60L)
        }
    }

    fun show(context: Context, controller: VideoPlaybackController, windowType: Int? = null): BottomSheetDialog {
        return showTimer(context, controller, windowType, present = Dialog::show) as BottomSheetDialog
    }

    internal fun showTimer(
        context: Context,
        controller: VideoPlaybackController,
        windowType: Int? = null,
        panel: PlayerSidePanel? = null,
        inPlayer: Boolean = false,
        present: (Dialog) -> Unit,
    ): Dialog {
        val themedContext = if (windowType == null) context else ContextThemeWrapper(context, R.style.AppTheme)
        val labels = intArrayOf(R.string.sleep_timer_off, R.string.sleep_timer_15, R.string.sleep_timer_30,
            R.string.sleep_timer_60, R.string.sleep_timer_end)
        val options = SleepTimerOption.entries
        val title = label(context, controller.sleepTimerState)
        val choices = labels.map(context::getString)
        val selected = controller.sleepTimerState.option.ordinal
        val select: (Int) -> Unit = { controller.setSleepTimer(options[it]) }
        val dialog = when {
            panel != null -> panel.apply {
                setOptionsContent(title, choices, selected, compact = true, onChoose = ::dismissAfter, onSelected = select)
            }
            inPlayer -> AppBottomSheetDialog(themedContext).apply {
                setOptionsContent(
                    title, choices, selected, R.string.sleep_timer_close,
                    compact = true, onSelected = select,
                )
            }
            else -> themedContext.createOptionsSheet(title, choices, selected, R.string.sleep_timer_close, onSelected = select)
        }
        windowType?.let { dialog.window?.setType(it) }
        val removeListener = controller.addStateListener {
            dialog.findViewById<TextView>(R.id.title)?.text = label(context, controller.sleepTimerState)
        }
        if (panel != null) panel.addOnClosed(removeListener)
        else dialog.setOnDismissListener { removeListener() }
        try {
            present(dialog)
        } catch (error: RuntimeException) {
            removeListener()
            throw error
        }
        return dialog
    }
}
