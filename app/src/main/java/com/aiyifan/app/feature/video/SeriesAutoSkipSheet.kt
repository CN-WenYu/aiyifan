package com.aiyifan.app.feature.video

import android.app.Dialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import com.aiyifan.app.R
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.ui.setAppSheetContent
import com.aiyifan.app.databinding.SheetSeriesAutoSkipBinding
import com.google.android.material.bottomsheet.BottomSheetDialog

internal object SeriesAutoSkipSheet {
    fun show(
        context: Context,
        times: SeriesSkipTimes,
        markers: SeriesSkipMarkers,
        episode: Episode?,
        durationMs: Long,
        sidePanel: PlayerSidePanel? = null,
        present: (Dialog) -> Unit = Dialog::show,
        onSave: (SeriesSkipTimes) -> Unit,
    ): Dialog {
        val sheet = sidePanel ?: PlayerBottomSheet(context)
        val binding = SheetSeriesAutoSkipBinding.inflate(LayoutInflater.from(sheet.context))
        ViewCompat.setAccessibilityHeading(binding.title, true)
        binding.skipTrack.clipToOutline = true
        bindTime(binding.introMinutes, binding.introSeconds, times.introSeconds)
        bindTime(binding.outroMinutes, binding.outroSeconds, times.outroSeconds)

        fun renderPreview() {
            val intro = readTime(binding.introMinutes, binding.introSeconds)
            val outro = readTime(binding.outroMinutes, binding.outroSeconds)
            val track = if (intro != null && outro != null) {
                SeriesSkipLabels.track(durationMs, episode?.opSecond, episode?.epSecond, SeriesSkipTimes(intro, outro))
            } else null
            binding.skipTimeline.isVisible = track != null
            if (track != null) {
                setWeight(binding.trackIntro, track.introMs.toFloat())
                setWeight(binding.trackMain, track.mainMs.toFloat())
                setWeight(binding.trackOutro, track.outroMs.toFloat())
                val introLabel = SeriesSkipLabels.duration(track.introMs / 1_000L)
                val outroLabel = SeriesSkipLabels.duration(track.outroMs / 1_000L)
                binding.trackIntroLabel.text = context.getString(R.string.series_skip_track_intro, introLabel)
                binding.trackOutroLabel.text = context.getString(R.string.series_skip_track_outro, outroLabel)
                binding.skipTimeline.contentDescription = context.getString(
                    R.string.series_skip_timeline_description,
                    introLabel,
                    SeriesSkipLabels.duration(track.mainMs / 1_000L),
                    outroLabel,
                )
            }
        }
        renderPreview()
        val fields = listOf(binding.introMinutes, binding.introSeconds, binding.outroMinutes, binding.outroSeconds)
        fields.forEach { field ->
            field.doAfterTextChanged {
                field.error = null
                renderPreview()
            }
        }
        binding.markIntroButton.isEnabled = markers.introSeconds != null
        binding.markIntroButton.setOnClickListener {
            markers.introSeconds?.let { bindTime(binding.introMinutes, binding.introSeconds, it) }
        }
        binding.markOutroButton.isEnabled = markers.outroSeconds != null
        binding.markOutroButton.setOnClickListener {
            markers.outroSeconds?.let { bindTime(binding.outroMinutes, binding.outroSeconds, it) }
        }
        binding.markUnavailable.isVisible = markers.introSeconds == null && markers.outroSeconds == null
        binding.saveButton.setOnClickListener {
            val intro = readTime(binding.introMinutes, binding.introSeconds, showError = true)
            val outro = readTime(binding.outroMinutes, binding.outroSeconds, showError = true)
            if (intro != null && outro != null) {
                onSave(SeriesSkipTimes(intro, outro))
                sheet.dismiss()
            } else {
                fields.firstOrNull { it.error != null }?.requestFocus()
            }
        }
        binding.resetButton.setOnClickListener {
            bindTime(binding.introMinutes, binding.introSeconds, 0L)
            bindTime(binding.outroMinutes, binding.outroSeconds, 0L)
        }
        if (sheet is BottomSheetDialog) sheet.setAppSheetContent(binding.root) else sheet.setContentView(binding.root)
        sheet.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        present(sheet)
        return sheet
    }

    private fun setWeight(view: View, value: Float) {
        view.updateLayoutParams<LinearLayout.LayoutParams> { weight = value }
    }

    private fun bindTime(minutes: EditText, seconds: EditText, totalSeconds: Long) {
        minutes.setText((totalSeconds / 60L).takeIf { it > 0L }?.toString().orEmpty())
        seconds.setText((totalSeconds % 60L).takeIf { it > 0L }?.toString()?.padStart(2, '0').orEmpty())
    }

    private fun readTime(minutes: EditText, seconds: EditText, showError: Boolean = false): Long? {
        val minutesValue = readNumber(minutes, SeriesSkipMarkers.MAX_MINUTES)
        val secondsValue = readNumber(seconds, 59L)
        if (showError) {
            minutes.error = if (minutesValue == null) minutes.context.getString(R.string.series_skip_minutes_error) else null
            seconds.error = if (secondsValue == null) seconds.context.getString(R.string.series_skip_seconds_error) else null
        }
        return if (minutesValue != null && secondsValue != null) minutesValue * 60L + secondsValue else null
    }

    private fun readNumber(field: EditText, max: Long): Long? =
        field.text.toString().trim().ifEmpty { "0" }.toLongOrNull()?.takeIf { it in 0L..max }
}
