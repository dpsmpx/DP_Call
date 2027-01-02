// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class NeuralStatus {
    OFF, LOADING, STARTING, ACTIVE, MODEL, FORMAT, OVERLOAD, HOT, UNAVAILABLE, SWITCH_FAILED, POWER_SAVE
}

/** Audio-thread writer, main-thread reader. No timers or allocation in the steady state. */
internal class FrameBudget(private val realtime: Boolean = true) {
    @Volatile var failure: NeuralStatus? = null
        private set
    @Volatile var frames = 0L
        private set
    private var slow = 0
    fun reject(reason: NeuralStatus) { failure = reason }
    fun complete(nanos: Long) {
        frames++
        if (!realtime) return
        slow = if (nanos >= 8_000_000L) slow + 1 else (slow - 1).coerceAtLeast(0)
        if (slow >= 3) reject(NeuralStatus.OVERLOAD)
    }
}

/** Only one callback may access the history. Retirement cannot block a callback,
 * free memory underneath JNI, or leak a delayed syllable across a mute interval. */
internal class RnnoiseStream(private val weights: ByteBuffer, realtime: Boolean = true) {
    private external fun workspaceSize(): Int
    private external fun prepare(memory: ByteBuffer, weights: ByteBuffer): Boolean
    private external fun filter(memory: ByteBuffer, weights: ByteBuffer, pcm: ByteBuffer, count: Int, reset: Boolean): Boolean
    private val memory = ByteBuffer.allocateDirect(workspaceSize())
    private val busy = AtomicBoolean()
    private val epoch = AtomicInteger()
    @Volatile private var retired = false
    @Volatile private var enabled = true
    private var previousEpoch = -1
    private var previousSize = 0
    val budget = FrameBudget(realtime)

    init { check(prepare(memory, weights)) }

    fun reset() { epoch.incrementAndGet() }
    fun enable(value: Boolean) {
        if (enabled == value) return
        reset()
        enabled = value
        reset()
    }

    fun process(pcm: ByteBuffer, frames: Int) {
        if (retired || !enabled || budget.failure != null || !busy.compareAndSet(false, true)) return
        try {
            val generation = epoch.get()
            if (retired || !enabled) return
            val start = System.nanoTime()
            val reset = previousEpoch != generation || previousSize != frames
            if (!filter(memory, weights, pcm, frames, reset)) {
                budget.reject(NeuralStatus.FORMAT)
                return
            }
            previousEpoch = generation
            previousSize = frames
            budget.complete(System.nanoTime() - start)
        } finally {
            busy.set(false)
            if (retired) wipe()
        }
    }

    fun retire() {
        retired = true
        wipe()
    }

    private fun wipe() {
        if (busy.compareAndSet(false, true)) {
            // Terminal state. Keep the guard claimed after erasing all audio history.
            memory.clear()
            while (memory.remaining() >= 8) memory.putLong(0L)
            while (memory.hasRemaining()) memory.put(0)
        }
    }
}

/** Verified weights are shared read-only by two independent, disposable histories. */
internal class NeuralSession private constructor(
    val microphone: RnnoiseStream?, val incoming: RnnoiseStream?
) {
    private var noMic = 0
    private var noIncoming = 0
    private var micCount = 0L
    private var incomingCount = 0L

    fun retire() {
        microphone?.retire()
        incoming?.retire()
    }

    /** Polled at 250 ms, never from the audio thread. No callback means we cannot
     * claim that the selected filter is actually running on this WebRTC build. */
    fun status(muted: Boolean, held: Boolean, hot: Boolean): NeuralStatus {
        if (hot) return NeuralStatus.HOT
        microphone?.budget?.failure?.let { return it }
        incoming?.budget?.failure?.let { return it }
        val mic = microphone?.budget?.frames ?: 0L
        val other = incoming?.budget?.frames ?: 0L
        noMic = if (microphone == null || muted || held || mic != micCount) 0 else noMic + 1
        noIncoming = if (incoming == null || held || other != incomingCount) 0 else noIncoming + 1
        micCount = mic
        incomingCount = other
        if (noMic >= 16 || noIncoming >= 16) return NeuralStatus.UNAVAILABLE
        return if ((microphone == null || mic >= 3) && (incoming == null || other >= 3)) NeuralStatus.ACTIVE
            else NeuralStatus.STARTING
    }

    companion object {
        /** Called on a worker, never from a codec or the main thread. */
        fun open(store: RnnoiseWeights, sound: CallSound, realtime: Boolean = true): NeuralSession {
            require(sound.neural)
            val bytes = store.verified()
            val model = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
            return NeuralSession(if (sound.microphone.neural) RnnoiseStream(model, realtime) else null,
                if (sound.incoming.neural) RnnoiseStream(model, realtime) else null)
        }
    }
}
