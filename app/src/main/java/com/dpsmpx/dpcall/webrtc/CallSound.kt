// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

enum class NoiseLevel(val id: Int) { OFF(0), LIGHT(1), STRONG(2) }

data class SoundChannel(val noise: NoiseLevel = NoiseLevel.LIGHT, val levelVoice: Boolean = false) {
    internal val code: Int get() = noise.id + if (levelVoice) 3 else 0
}

/** Stable, bounded key for the settings and the per-configuration review. */
data class CallSound(val microphone: SoundChannel = SoundChannel(), val incoming: SoundChannel = SoundChannel()) {
    val code: Int get() = microphone.code * 6 + incoming.code

    companion object {
        val LIGHT = CallSound()
        val ORIGINAL = both(SoundChannel(NoiseLevel.OFF))
        val STRONG = both(SoundChannel(NoiseLevel.STRONG, true))

        private fun both(channel: SoundChannel) = CallSound(channel, channel)
        private fun channel(code: Int) = SoundChannel(NoiseLevel.entries.single { it.id == code % 3 }, code >= 3)

        fun decode(code: Int, legacySuppression: Boolean): CallSound =
            if (code in 0..35) CallSound(channel(code / 6), channel(code % 6))
            else if (legacySuppression) LIGHT else ORIGINAL
    }
}
