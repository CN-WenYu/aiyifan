package com.aiyifan.app.feature.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGesturePolicyTest {

    @Test
    fun `left half starts a brightness gesture`() {
        assertEquals(PlayerGestureKind.BRIGHTNESS, PlayerGesturePolicy.kindFor(99f, 200))
    }

    @Test
    fun `right half starts a volume gesture`() {
        assertEquals(PlayerGestureKind.VOLUME, PlayerGesturePolicy.kindFor(100f, 200))
    }

    @Test
    fun `vertical adjustment clamps at maximum`() {
        assertEquals(255, PlayerGesturePolicy.adjustVertical(250, -1_000f, 500, 0, 255))
    }

    @Test
    fun `temporary speed starts only at the sides of a measured video`() {
        assertTrue(PlayerGesturePolicy.isBoostEdge(20f, 200))
        assertTrue(PlayerGesturePolicy.isBoostEdge(180f, 200))
        assertFalse(PlayerGesturePolicy.isBoostEdge(100f, 200))
        assertFalse(PlayerGesturePolicy.isBoostEdge(0f, 0))
    }
}
