// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.CallState

/** Retain only the last applied profile. The prompt survives the short ENDED
 * screen, but is dropped before another call can receive a stale action. */
internal class SoundReview private constructor(val generation: Int, val sound: CallSound) {
    companion object {
        fun afterCall(previous: CallUiState, generation: Int, systemCall: Boolean,
                      reviewed: (CallSound) -> Boolean): SoundReview? {
            if (systemCall || previous.state != CallState.CONNECTED || previous.connectedAt <= 0 ||
                (previous.sound.neural && previous.neuralStatus != com.dpsmpx.dpcall.webrtc.NeuralStatus.ACTIVE) ||
                reviewed(previous.sound)) return null
            return SoundReview(generation, previous.sound)
        }
    }
}
