// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingAndProtectionTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun absenceAndOldClientAreUnknown() {
        val tracker = RecordingPresenceTracker({ 0L })
        assertFalse(tracker.receive("mute:1"))
        assertFalse(tracker.receive("rec:v2:active"))
        assertEquals(RecordingPresence.UNKNOWN, tracker.current())
    }

    @Test fun exactWireStatesAndMalformedMessages() {
        val tracker = RecordingPresenceTracker({ 0L })
        for (s in listOf(RecordingPresence.INACTIVE, RecordingPresence.ACTIVE, RecordingPresence.PAUSED)) {
            assertTrue(tracker.receive(RecordingPresenceTracker.encode(s)!!))
            assertEquals(s, tracker.current())
        }
        assertFalse(tracker.receive("rec:v1:active-extra"))
        assertFalse(tracker.receive("rec:v1:unknown"))
        assertNull(RecordingPresenceTracker.encode(RecordingPresence.UNKNOWN))
        assertEquals(RecordingPresence.PAUSED, tracker.current())
    }

    @Test fun freshnessAndHeartbeat() {
        var now = 0L
        val tracker = RecordingPresenceTracker({ now })
        tracker.receive("rec:v1:active")
        now = 7_999
        assertEquals(RecordingPresence.ACTIVE, tracker.current())
        tracker.receive("rec:v1:active")
        now = 15_999
        assertEquals(RecordingPresence.UNKNOWN, tracker.current())
    }

    @Test fun reconnectAndNewCallReset() {
        val tracker = RecordingPresenceTracker({ 0L })
        tracker.receive("rec:v1:active")
        tracker.reset()
        assertEquals(RecordingPresence.UNKNOWN, tracker.current())
    }

    @Test fun passwordEnvelopeRoundTripAndWrongPassword() {
        val key = ByteArray(32) { it.toByte() }
        val pw = "correct test password".toCharArray()
        val envelope = PasswordKeyEnvelope.wrap(pw, key)
        assertEquals(PasswordKeyEnvelope.ENVELOPE_SIZE, envelope.size)
        assertArrayEquals(key, PasswordKeyEnvelope.unwrap(pw, envelope))
        assertThrows(Exception::class.java) {
            PasswordKeyEnvelope.unwrap("incorrect password".toCharArray(), envelope)
        }
        assertFalse(envelope.contentEquals(PasswordKeyEnvelope.wrap(pw, key)))
    }

    @Test fun passwordEnvelopeTamperAndShortPassword() {
        val pw = "synthetic password".toCharArray()
        val raw = ByteArray(32)
        val envelope = PasswordKeyEnvelope.wrap(pw, raw)
        envelope[envelope.lastIndex] = (envelope.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { PasswordKeyEnvelope.unwrap(pw, envelope) }
        assertThrows(IllegalArgumentException::class.java) { PasswordKeyEnvelope.wrap("short".toCharArray(), raw) }
        assertThrows(IllegalArgumentException::class.java) { PasswordKeyEnvelope.unwrap(pw, byteArrayOf(1)) }
    }

    @Test fun accessGateRequiresSessionAndRevokes() {
        var now = 0L
        val session = ArchiveSessionPolicy({ now })
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val store = EncryptedArchiveStore(folder.newFolder().toPath(), key)
        val archive = AuthorizedArchive(store, session)
        val source = AudioSource("call.mp3") { ByteArrayInputStream(byteArrayOf(1,2,3)) }
        assertThrows(SecurityException::class.java) { archive.list() }
        assertThrows(SecurityException::class.java) { archive.import(source) }
        session.authenticated()
        val record = (archive.import(source) as ImportResult.Added).recording
        assertEquals(1, archive.list().size)
        val out = ByteArrayOutputStream()
        archive.copyVerified(record.id,out)
        assertArrayEquals(byteArrayOf(1,2,3),out.toByteArray())
        now = session.idleTimeoutMs
        assertThrows(SecurityException::class.java) { archive.copyVerified(record.id,ByteArrayOutputStream()) }
        session.authenticated()
        archive.revoke()
        assertFalse(archive.isAuthorized())
    }
}
