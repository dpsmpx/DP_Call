// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import org.webrtc.ExternalAudioProcessingFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** One instance per direction. Only the audio callback mutates the envelope.
 * Each settings change publishes a fresh state, including between identical calls. */
internal class CallSoundProcessor(private val capture: Boolean) : ExternalAudioProcessingFactory.AudioProcessing {
    private class State(val channel: SoundChannel) {
        val gate = ReceiveNoiseGate(if (channel.noise == NoiseLevel.STRONG) -30f else ReceiveNoiseGate.CLOSED_DB)
        var gain = 1f
        fun reset() {
            gate.reset(0)
            gain = 1f
        }
    }

    @Volatile private var state = State(SoundChannel())

    fun configure(channel: SoundChannel) { state = State(channel) }
    override fun initialize(sampleRateHz: Int, numChannels: Int) = state.reset()
    override fun reset(newRate: Int) = state.reset()

    override fun process(numBands: Int, numFrames: Int, buffer: ByteBuffer) {
        val current = state
        val channel = current.channel
        // WebRTC already suppresses microphone noise in Light and Strong.
        val gate = channel.noise == NoiseLevel.STRONG || (!capture && channel.noise == NoiseLevel.LIGHT)
        if (!gate && !channel.levelVoice) return
        if (numFrames <= 0 || numBands !in 1..3 || numFrames > buffer.limit() / 4 / numBands || buffer.isReadOnly) return
        if (gate) current.gate.process(numBands, numFrames, buffer)
        if (!channel.levelVoice) return

        // WebRTC float samples use the int16 scale. Keep silence and weak backgrounds
        // at unity or below. No lookahead, no copied audio, no allocation per frame.
        buffer.order(ByteOrder.nativeOrder())
        val count = numBands * numFrames
        var energy = 0.0
        var peak = 0f
        for (i in 0 until count) {
            val value = buffer.getFloat(i * 4)
            if (!value.isFinite()) return
            energy += value.toDouble() * value
            peak = maxOf(peak, abs(value))
        }
        val rms = sqrt(energy / count).toFloat()
        val target = when {
            rms < 400f -> 1f
            else -> (3200f / rms).coerceIn(0.5f, 1.6f)
        }
        val ceiling = if (peak > 0f) min(1.6f, 32000f / peak) else 1f
        val from = min(current.gain, ceiling)
        val rate = if (target < from) 0.35f else 0.05f
        val to = min(ceiling, from + (target - from) * rate)
        val step = (to - from) / count
        for (i in 0 until count) {
            val gain = from + (i + 1) * step
            val offset = i * 4
            buffer.putFloat(offset, buffer.getFloat(offset) * if (rms < 400f) min(1f, gain) else gain)
        }
        current.gain = if (rms < 400f) min(1f, to) else to
    }
}
