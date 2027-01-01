// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.data

import android.content.SharedPreferences
import com.dpsmpx.dpcall.webrtc.CallSound

/** Uses the same preferences as the original noise suppression switch. */
internal class CallSoundPreferences(private val prefs: SharedPreferences) {
    var current: CallSound
        get() = CallSound.decode(prefs.getInt("p2p_sound_v1", -1), prefs.getBoolean("noise_suppression", true))
        set(value) { prefs.edit().putInt("p2p_sound_v1", value.code).apply() }

    fun reviewed(sound: CallSound) = prefs.contains("p2p_review_v1_" + sound.code)

    /** At most 64 local preferences. No contact, call ID, timestamp or audio. */
    fun finishReview(tried: CallSound, rating: Int, next: CallSound) {
        require(rating in 0..16) // 0 skipped, 1 good, otherwise 1 + issue flags
        prefs.edit().putInt("p2p_review_v1_" + tried.code, rating)
            .putInt("p2p_sound_v1", next.code).apply()
    }
}
