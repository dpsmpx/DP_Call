// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

enum class NoiseLevel(val id: Int) { OFF(0), LIGHT(1), STRONG(2), RNNOISE(3) }

data class SoundChannel(val noise: NoiseLevel = NoiseLevel.LIGHT, val levelVoice: Boolean = false) {
    val neural get() = noise == NoiseLevel.RNNOISE
    internal val code: Int get() = if (neural) (if (levelVoice) 7 else 6) else noise.id + if (levelVoice) 3 else 0
}

/** Keep the original (0..35) and neural (36..63) keys. Automatic has its own review. */
data class CallSound @JvmOverloads constructor(
    val microphone: SoundChannel = SoundChannel(),
    val incoming: SoundChannel = SoundChannel(),
    val automatic: Boolean = false
) {
    init {
        require(!automatic || (microphone == SoundChannel(NoiseLevel.RNNOISE) && incoming == SoundChannel()))
    }
    val neural get() = microphone.neural || incoming.neural
    val webRtcNs get() = microphone.noise == NoiseLevel.LIGHT || microphone.noise == NoiseLevel.STRONG
    val code: Int get() = when {
        automatic -> 64
        microphone.neural -> 48 + (microphone.code - 6) * 8 + incoming.code
        incoming.neural -> 36 + microphone.code * 2 + incoming.code - 6
        else -> microphone.code * 6 + incoming.code
    }

    companion object {
        val LIGHT = CallSound()
        val ORIGINAL = both(SoundChannel(NoiseLevel.OFF))
        val STRONG = both(SoundChannel(NoiseLevel.STRONG, true))
        val BALANCED = CallSound(microphone = SoundChannel(NoiseLevel.RNNOISE))
        val AUTOMATIC = BALANCED.copy(automatic = true)
        val MAXIMUM = both(SoundChannel(NoiseLevel.RNNOISE, true))

        private fun both(channel: SoundChannel) = CallSound(channel, channel)
        private fun channel(code: Int) = if (code >= 6) SoundChannel(NoiseLevel.RNNOISE, code == 7)
            else SoundChannel(NoiseLevel.entries.single { it.id == code % 3 }, code >= 3)

        fun decode(code: Int, legacySuppression: Boolean): CallSound = when (code) {
            in 0..35 -> CallSound(channel(code / 6), channel(code % 6))
            in 36..47 -> CallSound(channel((code - 36) / 2), channel(6 + code % 2))
            in 48..63 -> CallSound(channel(6 + (code - 48) / 8), channel(code % 8))
            64 -> AUTOMATIC
            else -> if (legacySuppression) LIGHT else ORIGINAL
        }
    }
}
