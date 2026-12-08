package com.aiyifan.app.feature.video

import androidx.media3.exoplayer.DefaultLoadControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackBufferPolicyTest {

    @Test
    fun `start threshold is lower than the media3 default while keeping rebuffer headroom`() {
        val policy = PlaybackBufferPolicy()
        val media3 = PlaybackBufferPolicy.Media3Default

        assertTrue(
            "起播门槛应低于 Media3 默认值，否则这次改动没有意义",
            policy.bufferForPlaybackMs < media3.bufferForPlaybackMs,
        )
        assertTrue(
            "重缓冲门槛不应低于默认值：弱网重缓冲需要更厚的缓冲才不易连续卡顿",
            policy.bufferForPlaybackAfterRebufferMs >= media3.bufferForPlaybackAfterRebufferMs,
        )
        assertEquals(
            "重缓冲门槛必须高于起播门槛，否则会反复进出缓冲态",
            true,
            policy.bufferForPlaybackAfterRebufferMs > policy.bufferForPlaybackMs,
        )
    }

    @Test
    fun `max buffer stays bounded so playback does not hoard memory`() {
        val policy = PlaybackBufferPolicy()
        assertTrue(policy.maxBufferMs in 1..60_000)
        assertTrue(policy.minBufferMs <= policy.maxBufferMs)
    }

    @Test
    fun `media3 default mirrors the documented 1_4_1 constants`() {
        val media3 = PlaybackBufferPolicy.Media3Default
        assertEquals(50_000, media3.minBufferMs)
        assertEquals(50_000, media3.maxBufferMs)
        assertEquals(2_500, media3.bufferForPlaybackMs)
        assertEquals(5_000, media3.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun `invalid combinations are rejected at construction`() {
        val failures = listOf(
            runCatching { PlaybackBufferPolicy(minBufferMs = 20_000, maxBufferMs = 10_000) },
            runCatching { PlaybackBufferPolicy(minBufferMs = 5_000, bufferForPlaybackMs = 6_000) },
            runCatching { PlaybackBufferPolicy(minBufferMs = 5_000, bufferForPlaybackAfterRebufferMs = 9_000) },
            runCatching { PlaybackBufferPolicy(maxBufferMs = 0) },
        )
        assertTrue("非法缓冲组合必须在构造时失败", failures.all { it.isFailure })
    }

    @Test
    fun `policy maps onto media3 buffer durations unchanged`() {
        // DefaultLoadControl 不暴露 getter，这里只验证参数本身与
        // Media3 契约一致（起播门槛 <= 最小缓冲），构建不抛异常。
        val policy = PlaybackBufferPolicy()
        assertEquals(1_000, policy.bufferForPlaybackMs)
        assertEquals(5_000, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(15_000, policy.minBufferMs)
        assertEquals(30_000, policy.maxBufferMs)
        val control = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                policy.minBufferMs,
                policy.maxBufferMs,
                policy.bufferForPlaybackMs,
                policy.bufferForPlaybackAfterRebufferMs,
            )
            .setPrioritizeTimeOverSizeThresholds(policy.prioritizeTimeOverSizeThresholds)
            .build()
        assertTrue(control is DefaultLoadControl)
    }
}
