package com.arflix.tv.ui.screens.player

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GmcStallTest {
    private var now = 100_000L
    private val stall = GmcStall { now }

    @Test
    fun `a stop while playing is reported with its length and speed`() {
        repeat(10) { stall.received(5_000_000); now += 1_000 }
        assertEquals(40.0, stall.mbps(10), 0.01)
        assertNull(stall.state(Player.STATE_BUFFERING, started = true, playWhenReady = true, positionMs = 3_725_000))
        now += 4_000
        val line = stall.state(Player.STATE_READY, started = true, playWhenReady = true, positionMs = 3_725_000)
        assertNotNull(line)
        assertTrue(line!!, line.startsWith("#1 at 1:02:05 lasted=4000ms mbpsBefore10s=40.0"))
    }

    @Test
    fun `start, pause and seek are not stalls`() {
        stall.state(Player.STATE_BUFFERING, started = false, playWhenReady = true, positionMs = 0)
        now += 3_000
        assertNull(stall.state(Player.STATE_READY, started = true, playWhenReady = true, positionMs = 0))
        stall.state(Player.STATE_BUFFERING, started = true, playWhenReady = false, positionMs = 0)
        now += 3_000
        assertNull(stall.state(Player.STATE_READY, started = true, playWhenReady = false, positionMs = 0))
        stall.moved()
        stall.state(Player.STATE_BUFFERING, started = true, playWhenReady = true, positionMs = 0)
        now += 3_000
        assertNull(stall.state(Player.STATE_READY, started = true, playWhenReady = true, positionMs = 0))
    }

    @Test
    fun `needed speed from size and length`() {
        assertEquals(88.9, GmcStall.neededMbps(100_000_000_000L, 9_000_000L), 0.1)
        assertEquals(0.0, GmcStall.neededMbps(0L, 9_000_000L), 0.0)
    }
}
