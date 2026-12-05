package com.aiyifan.app.feature.video

import android.content.Context
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.aiyifan.app.R
import com.aiyifan.app.core.ui.createAppBottomSheet
import com.aiyifan.app.core.ui.setAppSheetContent
import com.aiyifan.app.databinding.SheetSeriesAutoSkipBinding
import com.google.android.material.bottomsheet.BottomSheetDialog

internal object SeriesAutoSkipSheet {
    fun show(
        context: Context,
        times: SeriesSkipTimes,
        markers: SeriesSkipMarkers,
        totalSeconds: Long,
        onSave: (SeriesSkipTimes) -> Unit,
    ): BottomSheetDialog {
        val sheet = context.createAppBottomSheet()
        val binding = SheetSeriesAutoSkipBinding.inflate(LayoutInflater.from(sheet.context))
        ViewCompat.setAccessibilityHeading(binding.title, true)
        bindTime(binding.introMinutes, binding.introSeconds, times.introSeconds)
        bindTime(binding.outroMinutes, binding.outroSeconds, times.outroSeconds)
        fun renderSummaries() {
            val intro = readTime(binding.introMinutes, binding.introSeconds)
            val outro = readTime(binding.outroMinutes, binding.outroSeconds)
            binding.introValue.text = SeriesSkipLabels.duration(intro ?: 0L)
            binding.outroValue.text = SeriesSkipLabels.duration(outro ?: 0L)
            binding.introSummary.text = summary(context, intro)
            binding.outroSummary.text = summary(context, outro)
            // 时间轴必须跟着输入走：真机上打开弹窗时两个输入还是初始值，
            // 只在最后画一次的话，用户拖完 / 标完看到的时间轴仍是空的。
            renderTimeline(
                binding = binding,
                context = context,
                times = SeriesSkipTimes(
                    introSeconds = intro ?: 0L,
                    outroSeconds = outro ?: 0L,
                ),
                markers = markers,
                totalSeconds = totalSeconds,
            )
        }
        renderSummaries()
        listOf(binding.introMinutes, binding.introSeconds, binding.outroMinutes, binding.outroSeconds).forEach {
            it.doAfterTextChanged { renderSummaries() }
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

        fun showManualFields(visible: Boolean) {
            binding.manualFields.isVisible = visible
            binding.manualToggle.setText(if (visible) R.string.series_skip_hide_manual else R.string.series_skip_show_manual)
        }
        binding.manualToggle.setOnClickListener {
            val expand = !binding.manualFields.isVisible
            if (!expand) {
                sheet.window?.let { WindowCompat.getInsetsController(it, binding.root).hide(WindowInsetsCompat.Type.ime()) }
            }
            showManualFields(expand)
        }
        binding.saveButton.setOnClickListener {
            val intro = readTime(binding.introMinutes, binding.introSeconds, showError = true)
            val outro = readTime(binding.outroMinutes, binding.outroSeconds, showError = true)
            if (intro != null && outro != null) {
                onSave(SeriesSkipTimes(intro, outro))
                sheet.dismiss()
            } else {
                showManualFields(true)
            }
        }
        binding.resetButton.setOnClickListener {
            onSave(SeriesSkipTimes())
            sheet.dismiss()
        }
        sheet.setAppSheetContent(binding.root)
        sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        sheet.show()
        return sheet
    }

    /**
     * 跳过时间弹窗里的时间轴：按比例画出片头 / 正片 / 片尾。
     *
     * 比例用 [SeriesSkipLabels.track] 算，和上面两个时长输入共用同一套规则。
     * 拿不到时长（未就绪 / 单集 / 离线）时不硬画，整块换成 `trackEmpty`，
     * 与预览的 .track-empty 分支对应。整块只在「有本剧设置」时才出现。
     */
    private fun renderTimeline(
        binding: SheetSeriesAutoSkipBinding,
        context: Context,
        times: SeriesSkipTimes,
        markers: SeriesSkipMarkers,
        totalSeconds: Long,
    ) {
        val track = if (totalSeconds > 0L) {
            SeriesSkipLabels.track(
                introSeconds = times.introSeconds,
                outroSeconds = times.outroSeconds,
                totalSeconds = totalSeconds,
            )
        } else {
            null
        }
        // 与预览一致：能不能画时间轴只看 markers（= 能不能用播放位置标记），
        // 不看「设没设过本剧时间」。markers 为空（没有可标记的进度）时整块就是空态提示。
        // 注意这里和 canMark 是两层不同的判断：canMark 决定「能不能标记」，
        // 这里决定「标记指向哪里」。播到第 30 秒也能标记，不必等到 60 秒。
        val hasTimeline = track != null &&
            (markers.introSeconds != null || markers.outroSeconds != null)
        binding.skipTimeline.isVisible = hasTimeline
        binding.trackEmpty.isVisible = !hasTimeline
        if (!hasTimeline || track == null) return

        // android:clipToOutline 这个 XML 属性到 API 31 才加入（lint 会报 UnusedAttribute），
        // 项目的 minSdk 是 24，所以布局里写它等于没写——时间轴两端的直角会照常盖掉圆角。
        // 编程方式的 setClipToOutline() 从 API 21 就有，这里显式补上。
        binding.skipTrack.clipToOutline = true

        fun setWeight(view: android.view.View, weight: Int) {
            view.layoutParams = (view.layoutParams as LinearLayout.LayoutParams).apply {
                this.weight = weight.toFloat()
            }
        }
        setWeight(binding.trackIntro, track.introPercent)
        setWeight(binding.trackMain, track.mainPercent)
        setWeight(binding.trackOutro, track.outroPercent)

        binding.trackIntroLabel.text = context.getString(
            R.string.series_skip_track_intro,
            SeriesSkipLabels.duration(track.introSeconds),
        )
        binding.trackOutroLabel.text = context.getString(
            R.string.series_skip_track_outro,
            SeriesSkipLabels.duration(track.outroSeconds),
        )
        // 读屏描述必须用和 track() 同一套夹取结果：用户可能把片头 / 片尾都填得比总时长还长，
        // 这时时间轴按夹取后的值画，描述若用原始值会念出「正片 00:00」。
        binding.skipTimeline.contentDescription = context.getString(
            R.string.series_skip_timeline_description,
            SeriesSkipLabels.duration(track.introSeconds),
            SeriesSkipLabels.duration(track.mainSeconds),
            SeriesSkipLabels.duration(track.outroSeconds),
        )
    }

    private fun bindTime(minutes: EditText, seconds: EditText, totalSeconds: Long) {
        if (totalSeconds > 0L) {
            minutes.setText((totalSeconds / 60L).toString())
            seconds.setText((totalSeconds % 60L).toString())
        }
        minutes.error = null
        seconds.error = null
    }

    private fun summary(context: Context, seconds: Long?): String = when (seconds) {
        null -> context.getString(R.string.series_skip_invalid_value)
        0L -> context.getString(R.string.series_skip_default_value)
        else -> SeriesSkipLabels.duration(seconds)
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
