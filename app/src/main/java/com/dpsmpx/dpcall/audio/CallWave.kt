// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlinx.coroutines.delay

/** One source per direction and per call. No PCM, view or coroutine references on the audio thread. */
internal class CallWave {
    private val reader = AtomicReference<Window?>()
    @Volatile private var closed = false
    @Volatile var audible = true
    val observing get() = reader.get() != null

    // The UI can request one peak at a time. A stalled or hidden UI cannot produce a backlog.
    private class Window {
        val peak = AtomicInteger(WAITING)
        val budget = WaveformBudget(1_000_000L)
    }

    /** Single writer, after the voice filter. Preserve WebRTC's buffer and cursor. */
    fun offer(pcm: ByteBuffer, count: Int) {
        val window = reader.get() ?: return
        if (!audible || window.peak.get() != WAITING || count !in 1..960 ||
            pcm.position() != 0 || count > pcm.limit() / 4) return
        val start = System.nanoTime()
        val order = pcm.order()
        var peak = 0f
        try {
            pcm.order(ByteOrder.nativeOrder())
            for (i in 0 until count) {
                val value = pcm.getFloat(4 * i)
                if (!value.isFinite()) return
                peak = maxOf(peak, abs(value))
            }
        } finally {
            pcm.order(order)
        }
        window.budget.record(System.nanoTime() - start)
        val level = if (window.budget.exceeded) SLOW else (peak / 256f + .5f).toInt().coerceIn(0, 128)
        if (audible) window.peak.compareAndSet(WAITING, level)
    }

    suspend fun stream(publish: (Int) -> Unit): WaveformStop {
        val window = Window()
        if (closed || !reader.compareAndSet(null, window)) return WaveformStop.UNAVAILABLE
        try {
            var missing = 0
            while (!closed && audible && reader.get() === window) {
                delay(WAVE_INTERVAL_MS)
                if (closed || !audible || reader.get() !== window) break
                when (val peak = window.peak.getAndSet(WAITING)) {
                    SLOW -> return WaveformStop.SLOW
                    WAITING -> if (++missing >= 12) return WaveformStop.UNAVAILABLE
                    else -> {
                        missing = 0
                        publish(peak)
                    }
                }
            }
            return WaveformStop.UNAVAILABLE
        } finally {
            reader.compareAndSet(window, null)
            window.peak.set(0)
        }
    }

    fun close() {
        closed = true
        reader.getAndSet(null)?.peak?.set(0)
    }

    private companion object {
        const val WAITING = -1
        const val SLOW = -2
    }
}

internal class CallWaves(receive: Boolean = true, send: Boolean = true) {
    val incoming = if (receive) CallWave() else null
    val microphone = if (send) CallWave() else null
    fun close() {
        incoming?.close()
        microphone?.close()
    }
}
