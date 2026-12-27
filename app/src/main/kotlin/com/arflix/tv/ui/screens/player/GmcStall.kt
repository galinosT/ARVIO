package com.arflix.tv.ui.screens.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer

/*
 * GMC Test: every time a playing film stops to load, and how fast the file was coming in — so a
 * stall can be told apart: the film needs more than arrives (connection, server or box), or it
 * arrives fast enough and something else stopped it. Sent to the gmc-server (POST /v1/debug,
 * event "stall"). A stop that follows a seek or the start is not a stall.
 */
@OptIn(UnstableApi::class)
internal class GmcStall(
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    /** Bytes received per second, the last [SECONDS] seconds. */
    private val bytes = LongArray(SECONDS)
    private val second = LongArray(SECONDS) { -1L }

    private var stoppedAtMs = 0L
    private var positionMs = 0L
    private var ignoreUntilMs = 0L
    private var before = 0.0
    private var count = 0

    fun received(amount: Int) {
        if (amount <= 0) return
        val now = clock() / 1_000
        val slot = (now % SECONDS).toInt()
        synchronized(bytes) {
            if (second[slot] != now) {
                second[slot] = now
                bytes[slot] = 0L
            }
            bytes[slot] += amount.toLong()
        }
    }

    /** Mbps over the [seconds] full seconds before now. */
    fun mbps(seconds: Int): Double {
        val now = clock() / 1_000
        val span = seconds.coerceIn(1, SECONDS - 1)
        val total = synchronized(bytes) {
            (0 until SECONDS).sumOf { if (second[it] in (now - span) until now) bytes[it] else 0L }
        }
        return total * 8.0 / span / 1_000_000.0
    }

    /** A new source: nothing counted yet. */
    fun reset() {
        stoppedAtMs = 0L
        count = 0
        ignoreUntilMs = 0L
    }

    /** The viewer moved: loading right after is expected. */
    fun moved() {
        ignoreUntilMs = clock() + AFTER_SEEK_MS
        stoppedAtMs = 0L
    }

    /** Playback state while the film is under way; returns the line to send when a stall ended. */
    fun state(playbackState: Int, started: Boolean, playWhenReady: Boolean, positionMs: Long): String? {
        val now = clock()
        if (playbackState == Player.STATE_BUFFERING) {
            if (started && playWhenReady && now >= ignoreUntilMs && stoppedAtMs == 0L) {
                stoppedAtMs = now
                this.positionMs = positionMs
                before = mbps(10)
            }
            return null
        }
        if (stoppedAtMs == 0L) return null
        val lastedMs = now - stoppedAtMs
        stoppedAtMs = 0L
        if (playbackState != Player.STATE_READY || lastedMs < MIN_STALL_MS || count >= MAX_REPORTS) return null
        count++
        val during = mbps((lastedMs / 1_000).toInt().coerceIn(1, 30))
        return "#%d at %d:%02d:%02d lasted=%dms mbpsBefore10s=%.1f mbpsDuring=%.1f".format(
            java.util.Locale.US, count, this.positionMs / 3_600_000, this.positionMs / 60_000 % 60,
            this.positionMs / 1_000 % 60, lastedMs, before, during
        )
    }

    /** Counts what [factory]'s sources receive. */
    fun counting(factory: DataSource.Factory): DataSource.Factory =
        if (!GmcStart.active) factory else DataSource.Factory { Counting(factory.createDataSource()) }

    private inner class Counting(private val source: DataSource) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) = source.addTransferListener(transferListener)
        override fun open(dataSpec: DataSpec): Long = source.open(dataSpec)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            source.read(buffer, offset, length).also(::received)
        override fun getUri(): Uri? = source.uri
        override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders
        override fun close() = source.close()
    }

    companion object {
        private const val SECONDS = 60
        private const val AFTER_SEEK_MS = 8_000L
        private const val MIN_STALL_MS = 300L
        private const val MAX_REPORTS = 40

        /** What the film needs on average, from its size and length; 0 when unknown. */
        fun neededMbps(fileBytes: Long, durationMs: Long): Double =
            if (fileBytes <= 0L || durationMs <= 0L || durationMs == C.TIME_UNSET) 0.0
            else fileBytes * 8.0 / durationMs / 1_000.0

        fun formats(player: ExoPlayer): String =
            "video=${player.videoFormat?.width}x${player.videoFormat?.height}/${player.videoFormat?.codecs} " +
                "audio=${player.audioFormat?.sampleMimeType}"
    }
}
