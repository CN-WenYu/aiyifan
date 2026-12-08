package com.aiyifan.app.feature.video

/**
 * 起播缓冲参数。
 *
 * Media3 默认要缓冲 2.5s 才开始播放（重缓冲 5s）。对点播来说，
 * 用户按下播放后等待的是「首帧出现」，而不是「已缓冲 2.5s」；
 * 首段已经足够解码时再攒 2.5s 只是把等待前置到用户身上。
 *
 * 这里把起播门槛降到 1.0s，同时保留 30s 的后台缓冲上限，
 * 以及 5s 的重缓冲门槛——弱网下重缓冲时仍要求更厚的缓冲，
 * 避免画面一卡再卡。
 */
internal data class PlaybackBufferPolicy(
    val minBufferMs: Int = 15_000,
    val maxBufferMs: Int = 30_000,
    val bufferForPlaybackMs: Int = 1_000,
    val bufferForPlaybackAfterRebufferMs: Int = 5_000,
    /** 时间优先于体积：弱网下先保证能播，而不是先攒满字节配额。 */
    val prioritizeTimeOverSizeThresholds: Boolean = true,
) {
    init {
        require(minBufferMs >= 0 && maxBufferMs > 0) { "缓冲区间必须为正" }
        require(minBufferMs <= maxBufferMs) { "最小缓冲不得超过最大缓冲" }
        require(bufferForPlaybackMs in 0..minBufferMs) { "起播门槛不得超过最小缓冲" }
        require(bufferForPlaybackAfterRebufferMs in 0..minBufferMs) { "重缓冲门槛不得超过最小缓冲" }
    }

    companion object {
        /** Media3 1.4.1 的默认值，用于对照与回退。 */
        val Media3Default = PlaybackBufferPolicy(
            minBufferMs = 50_000,
            maxBufferMs = 50_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 5_000,
            prioritizeTimeOverSizeThresholds = false,
        )
    }
}
