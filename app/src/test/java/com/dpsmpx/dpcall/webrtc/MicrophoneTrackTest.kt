// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import org.junit.Assert.*
import org.junit.Test
import org.webrtc.AudioTrack

class MicrophoneTrackTest {
    // Use the actual AAR class with a nonzero placeholder handle. No JNI calls.
    // WebRTC api/media_stream_track.h returns whether set_enabled changed the flag.
    private class Track(var active: Boolean = true) : AudioTrack(1L) {
        var writes = 0
        var releases = 0
        var ignoreWrite = false
        var failRead = false

        override fun enabled(): Boolean {
            check(!failRead) { "Track unavailable" }
            return active
        }

        override fun setEnabled(enable: Boolean): Boolean {
            writes++
            val changed = active != enable
            if (!ignoreWrite) active = enable
            return changed
        }

        override fun dispose() { releases++ }
    }

    @Test fun newTrackIsAlreadyEnabledForOfferAndAnswer() {
        val track = Track()
        track.prepareMicrophone(true)
        assertTrue(track.enabled())
        assertEquals(0, track.writes)
        assertEquals(0, track.releases)
    }

    @Test fun replacementPreservesMuteOrHoldBeforeAttachingToSender() {
        val track = Track()
        track.prepareMicrophone(false)
        track.prepareMicrophone(false)
        assertFalse(track.enabled())
        assertEquals(1, track.writes)
        assertEquals(0, track.releases)
    }

    @Test fun disabledTrackCanBeEnabled() {
        val track = Track(active = false)
        track.prepareMicrophone(true)
        assertTrue(track.enabled())
        assertEquals(1, track.writes)
        assertEquals(0, track.releases)
    }

    @Test fun unconfirmedMuteRejectsAndReleasesReplacementEvenIfSetterReturnsTrue() {
        val track = Track().apply { ignoreWrite = true }
        assertThrows(IllegalStateException::class.java) { track.prepareMicrophone(false) }
        assertEquals(1, track.releases)
    }

    @Test fun unreadableTrackIsReleasedWithoutEnablingIt() {
        val track = Track(active = false).apply { failRead = true }
        assertThrows(IllegalStateException::class.java) { track.prepareMicrophone(true) }
        assertEquals(0, track.writes)
        assertEquals(1, track.releases)
    }
}
