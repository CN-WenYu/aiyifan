package com.aiyifan.app.feature.video

internal data class SeriesSkipMarkers(
    val introSeconds: Long? = null,
    val outroSeconds: Long? = null,
) {
    companion object {
        const val MAX_MINUTES = 999L
        private const val SECONDS_PER_MINUTE = 60L
        private const val MILLIS_PER_SECOND = 1_000L
        private const val MAX_SECONDS = MAX_MINUTES * SECONDS_PER_MINUTE + 59L

        fun fromPlayback(positionMs: Long, durationMs: Long): SeriesSkipMarkers {
            if (positionMs <= 0L || positionMs >= durationMs) return SeriesSkipMarkers()
            fun validSeconds(valueMs: Long): Long? {
                val wholeSeconds = valueMs / MILLIS_PER_SECOND
                val rounded = wholeSeconds + if (valueMs % MILLIS_PER_SECOND >= 500L) 1L else 0L
                return rounded.takeIf { it in 1L..MAX_SECONDS && it * MILLIS_PER_SECOND < durationMs }
            }
            return SeriesSkipMarkers(validSeconds(positionMs), validSeconds(durationMs - positionMs))
        }

        /**
         * 能否用当前进度标记片头 / 片尾。
         *
         * 只看「同一集 + 有真实时长 + 有播放进度」，刻意不依赖播放器的 isLoading / isReady：
         * 那两个是给进度条拖拽用的（见 VideoPlayerController.canSeek），
         * 播放中短暂缓冲或引擎刚就绪时它们为 false，但时长与位置其实都已可用。
         * 之前两者绑在一起，导致播放中打开设置时时间轴和「标为…」按钮全灰。
         */
        fun canMark(
            sameEpisode: Boolean,
            hasPlaybackError: Boolean,
            positionMs: Long,
            durationMs: Long,
        ): Boolean =
            sameEpisode && !hasPlaybackError && durationMs > 0L && positionMs in 1L until durationMs
    }
}
