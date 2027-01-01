// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import com.dpsmpx.dpcall.audio.CallWave
import org.webrtc.ExternalAudioProcessingFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** One instance per direction. Only the audio callback mutates the envelope.
 * Each settings change publishes a fresh state, including between identical calls. */
internal class CallSoundProcessor(private val capture: Boolean) : ExternalAudioProcessingFactory.AudioProcessing {
    private class State(val channel: SoundChannel, val stream: RnnoiseStream? = null, val wave: CallWave? = null) {
        val gate = ReceiveNoiseGate(if (channel.noise == NoiseLevel.STRONG) -30f else ReceiveNoiseGate.CLOSED_DB)
        var gain = 1f
        fun reset() {
            gate.reset(0)
            stream?.reset()
            gain = 1f
        }
    }

    @Volatile private var state = State(SoundChannel())

    @Volatile private var rate = 0
    @Volatile private var channels = 0
    @JvmOverloads
    fun configure(channel: SoundChannel, stream: RnnoiseStream? = null, wave: CallWave? = null) {
        require(channel.neural == (stream != null))
        state = State(channel, stream, wave)
    }
    override fun initialize(sampleRateHz: Int, numChannels: Int) {
        channels = numChannels
        reset(sampleRateHz)
    }
    override fun reset(newRate: Int) {
        rate = newRate
        state.reset()
    }

    override fun process(numBands: Int, numFrames: Int, buffer: ByteBuffer) {
        val current = state
        val channel = current.channel
        // Full-band WebRTC callbacks can report the internal band count as
        // well as the full frame length. Never concatenate split frequency bands.
        val full = numFrames * 100 == rate && rate > 0
        val bands = if (full) 1 else numBands
        current.stream?.let { stream ->
            if (!full || channels != 1 || numBands !in 1..3 ||
                (numFrames != 160 && numFrames != 320 && numFrames != 480) ||
                !buffer.isDirect || buffer.isReadOnly || buffer.position() != 0 || buffer.limit() < numFrames * 4) {
                stream.budget.reject(NeuralStatus.FORMAT)
                return
            }
            stream.process(buffer, numFrames)
        }
        // WebRTC already suppresses microphone noise in Light and Strong.
        val gate = channel.noise == NoiseLevel.STRONG || (!capture && channel.noise == NoiseLevel.LIGHT)
        if (!gate && !channel.levelVoice && current.wave?.observing != true) return
        if (numFrames <= 0 || numBands !in 1..3 || numFrames > buffer.limit() / 4 / bands || buffer.isReadOnly) return
        if (gate) current.gate.process(bands, numFrames, buffer)
        val count = bands * numFrames
        if (channel.levelVoice) level(current, count, buffer)
        current.wave?.offer(buffer, count)
    }

    private fun level(current: State, count: Int, buffer: ByteBuffer) {
        // WebRTC float samples use the int16 scale. Keep silence and weak backgrounds
        // at unity or below. No lookahead, no copied audio, no allocation per frame.
        buffer.order(ByteOrder.nativeOrder())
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
