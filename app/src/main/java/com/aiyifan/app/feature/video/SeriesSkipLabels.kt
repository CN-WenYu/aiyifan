package com.aiyifan.app.feature.video

import android.content.Context
import com.aiyifan.app.R
import java.util.Locale

/**
 * 跳过时间的展示文案。
 *
 * 抽出来是因为有两处要显示同一组数值：跳过设置弹窗里的实时预览，
 * 以及播放页「自动跳过片头片尾」那一行的副标题。
 * 之前这里各自硬编码，副标题一直显示固定提示「开启后按本剧设置的时长跳过」，
 * 用户看不到自己到底设成了多少。两者必须由同一函数产出，否则又会各说各话。
 */
internal object SeriesSkipLabels {

    /** 「片头 01:30 · 片尾 01:30」；单集只有片头时省略片尾；两者都为 0 时用默认文案。 */
    fun summary(context: Context, times: SeriesSkipTimes): String {
        val intro = times.introSeconds
        val outro = times.outroSeconds
        val parts = buildList {
            add(context.getString(R.string.series_skip_intro_value, intro / 60L, intro % 60L))
            if (outro > 0L) add(context.getString(R.string.series_skip_outro_value, outro / 60L, outro % 60L))
        }
        return parts.joinToString(" · ")
    }

    /** 单个时长的「01:30」形式，供输入框旁的实时预览使用。 */
    fun duration(seconds: Long): String =
        String.format(Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)

    /**
     * 时间轴三段：百分比用于 weight，秒数用于标签与读屏描述。
     *
     * 秒数必须随百分比一起给出：两者都经过 [track] 的同一套夹取，
     * 调用方若拿原始输入值算「正片剩多久」，会和画出来的比例对不上。
     */
    data class Track(
        val introPercent: Int,
        val mainPercent: Int,
        val outroPercent: Int,
        val introSeconds: Long,
        val mainSeconds: Long,
        val outroSeconds: Long,
    )

    /**
     * 时间轴比例：片头 / 片尾按设置时长，正片是剩下的部分，再折算成百分比。
     *
     * 与预览的算法一致：先夹住片头，给正片留 60 秒，片尾再夹；总时长无效时返回 null，
     * 调用方切到空态提示。[totalSeconds] 必须来自真实播放时长，不能拿进度条长度代替。
     */
    fun track(introSeconds: Long, outroSeconds: Long, totalSeconds: Long): Track? {
        if (totalSeconds <= 0L) return null
        // 先给正片留 60 秒，再把上限夹到非负：totalSeconds 小于 60 时
        // totalSeconds - 60L 是负数，直接交给 coerceIn(0L, 负数) 会抛 IllegalArgumentException。
        // 这类短内容（短片 / 单集很短的短剧）夹取后片头 / 片尾都归零，时间轴退化成全正片而不是崩掉。
        val introLimit = (totalSeconds - 60L).coerceAtLeast(0L)
        val intro = introSeconds.coerceIn(0L, introLimit)
        val outroLimit = (totalSeconds - intro - 60L).coerceAtLeast(0L)
        val outro = outroSeconds.coerceIn(0L, outroLimit)
        val main = totalSeconds - intro - outro
        val pIntro = (intro * 100L / totalSeconds).toInt()
        val pOutro = (outro * 100L / totalSeconds).toInt()
        val pMain = 100 - pIntro - pOutro
        return Track(
            introPercent = pIntro,
            mainPercent = pMain,
            outroPercent = pOutro,
            introSeconds = intro,
            mainSeconds = main,
            outroSeconds = outro,
        )
    }
}
