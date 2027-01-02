// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptVersionsTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val speech = AsrModel("asr", "1", "fixture", "test", "a".repeat(64), 1)
    private val first = TranscriptSegment(100, 440, "первичный", SpeakerLabels.code(1))
    private val base = LocalTranscript(speech, listOf(first),
        DiarizationRun.from("b".repeat(64), listOf(first)))
    private val other = LocalTranscript(speech, listOf(TranscriptSegment(120, 470, "следующий")))
    private lateinit var record: ArchiveRecording
    private lateinit var archive: AuthorizedArchive
    private val id get() = record.id
    private fun reopen() = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
        ArchiveSessionPolicy({ 0L }).apply { authenticated() })

    @Before fun init() {
        archive = reopen()
        record = (archive.import(AudioSource("call.wav") { byteArrayOf(1,2,3).inputStream() })
            as ImportResult.Added).recording
    }

    private fun preview(result: LocalTranscript, expected: LocalTranscript? = archive.transcript(id),
                        cancelled: () -> Boolean = { false }): TranscriptReview {
        val engine = object : LocalAsrEngine {
            override val model = speech
            override fun transcribe(audio: SeekableAudio, cancelled: () -> Boolean,
                                    onSegment: (TranscriptSegment) -> Unit): LocalTranscript {
                assertEquals(3L, audio.size)
                result.segments.forEach(onSegment)
                return result
            }
            override fun close() {}
        }
        return TranscriptionRunner(archive).preview(record, expected, engine, cancelled)
    }

    @Test fun firstRecognitionAndDiscardedRetryDoNotWriteBeforeSelection() {
        val firstReview = preview(base)
        assertNull(archive.transcript(id))
        archive.selectTranscript(firstReview)
        assertEquals(TranscriptVersions(base), archive.transcriptVersions(id))
        val before = Files.readAllBytes(folder.root.toPath().resolve("$id/transcript.enc"))
        val retry = preview(other)
        assertFalse(retry.displacesPrevious)
        assertEquals(base, retry.current)
        assertEquals(other, retry.candidate)
        assertArrayEquals(before, Files.readAllBytes(folder.root.toPath().resolve("$id/transcript.enc")))
    }

    @Test fun swapSurvivesReopeningAndPreservesCorrectionsAndReviewedSpeakers() {
        archive.saveTranscript(id, base)
        val edited = archive.correctTranscript(id, 0, TaskSourceFingerprint.of(first), "исправлено")
        val labeled = archive.labelSpeaker(id, 0, TaskSourceFingerprint.of(edited.segments.first()), 2)
        assertEquals(1, archive.searchTranscripts("исправлено").size)
        archive.selectTranscript(preview(other))
        assertTrue(archive.searchTranscripts("исправлено").isEmpty())
        assertEquals(1, archive.searchTranscripts("следующий").size)
        archive = reopen()
        val revised = archive.correctTranscript(id, 0, TaskSourceFingerprint.of(other.segments.first()), "третье")
        val next = archive.labelSpeaker(id, 0, TaskSourceFingerprint.of(revised.segments.first()), 1)
        val back = archive.reviewPrevious(record, next)
        assertTrue(back.restoring)
        assertFalse(back.displacesPrevious)
        assertEquals(labeled, archive.selectTranscript(back))
        assertEquals(1, archive.searchTranscripts("исправлено").size)
        assertEquals(TranscriptVersions(labeled, next), reopen().transcriptVersions(id))
        assertEquals(next, archive.selectTranscript(archive.reviewPrevious(record, labeled)))
        assertEquals(TranscriptVersions(next, labeled), archive.transcriptVersions(id))
        val bytes = ByteArrayOutputStream()
        archive.copyVerified(id, bytes)
        assertArrayEquals(byteArrayOf(1,2,3), bytes.toByteArray())
    }

    @Test fun onlyTwoSlotsAndBackupCarriesBoth() {
        archive.saveTranscript(id, base)
        archive.selectTranscript(preview(other))
        val third = LocalTranscript(speech, listOf(first.copy(text = "замена")))
        val review = preview(third)
        assertTrue(review.displacesPrevious)
        archive.selectTranscript(review)
        val password = "backup-fixture-password".toCharArray()
        val out = ByteArrayOutputStream()
        archive.exportBackup(out, password)
        val staged = ArchiveBackup.stage(out.toByteArray().inputStream(), password, folder.newFolder().toPath())
        val raw = PasswordKeyEnvelope.unwrap(password, staged.passwordEnvelope)
        val store = try { EncryptedArchiveStore(staged.directory, SecretKeySpec(raw, "AES")) }
            finally { raw.fill(0) }
        assertEquals(TranscriptVersions(third, other), store.readVersions(id) {})
    }

    @Test fun encryptedHistoryRetainsWordTimingAcrossCorrectionAndRecovery() {
        val word = TranscriptWord(0, first.text.length, first.startMs, first.endMs, 430)
        val timed = base.copy(originalWordTimings = mapOf(0 to listOf(word)))
        archive.selectTranscript(preview(timed))
        val edited = archive.correctTranscript(id, 0, TaskSourceFingerprint.of(first), "исправлено")
        archive.selectTranscript(preview(other))
        val password = "backup-words-fixture".toCharArray()
        val out = ByteArrayOutputStream()
        archive.exportBackup(out, password)
        val staged = ArchiveBackup.stage(out.toByteArray().inputStream(), password, folder.newFolder().toPath())
        val raw = PasswordKeyEnvelope.unwrap(password, staged.passwordEnvelope)
        val store = try { EncryptedArchiveStore(staged.directory, SecretKeySpec(raw, "AES")) }
            finally { raw.fill(0) }
        val restored = AuthorizedArchive(store, ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val back = restored.selectTranscript(restored.reviewPrevious(record, other))
        assertEquals(edited, back)
        assertTrue(back.wordsAt(0).isEmpty())
        val original = restored.correctTranscript(id, 0, TaskSourceFingerprint.of(back.segments.first()), null)
        assertEquals(listOf(word), original.wordsAt(0))
        assertEquals(other, restored.transcriptVersions(id)?.previous)
    }

    @Test fun sameEmptyAndWrongModelCannotReplaceSavedText() {
        archive.saveTranscript(id, base)
        val same = preview(base)
        assertTrue(same.unchanged)
        assertThrows(IllegalArgumentException::class.java) { archive.selectTranscript(same) }
        val empty = preview(LocalTranscript(speech, emptyList()))
        assertFalse(empty.selectable)
        assertThrows(IllegalArgumentException::class.java) { archive.selectTranscript(empty) }
        assertThrows(IllegalArgumentException::class.java) { preview(other.copy(model = speech.copy(id = "changed"))) }
        assertEquals(TranscriptVersions(base), archive.transcriptVersions(id))
    }

    @Test fun staleReviewAfterEditAndReplayAreRejected() {
        archive.saveTranscript(id, base)
        val retry = preview(other)
        val edit = archive.correctTranscript(id, 0, TaskSourceFingerprint.of(first), "правка")
        assertThrows(IllegalStateException::class.java) { archive.selectTranscript(retry) }
        assertThrows(IllegalStateException::class.java) { preview(other, base) }
        val fresh = preview(other)
        archive.selectTranscript(fresh)
        assertThrows(IllegalStateException::class.java) { archive.selectTranscript(fresh) }
        assertEquals(TranscriptVersions(other, edit), archive.transcriptVersions(id))
    }

    @Test fun cancellationFailedWriteAndSessionChangeLeaveBothVersionsIntact() {
        archive.saveTranscript(id, base)
        archive.selectTranscript(preview(other))
        val back = archive.reviewPrevious(record, other)
        assertThrows(CancellationException::class.java) { archive.selectTranscript(back) { true } }
        assertThrows(CancellationException::class.java) { preview(base, other) { true } }
        val tooLong = LocalTranscript(speech, listOf(first.copy(text = "x".repeat(65537))))
        assertThrows(IllegalArgumentException::class.java) { archive.selectTranscript(preview(tooLong)) }
        archive.revoke()
        assertThrows(SecurityException::class.java) { archive.selectTranscript(back) }
        archive = reopen()
        assertThrows(IllegalArgumentException::class.java) { archive.selectTranscript(back) }
        assertEquals(TranscriptVersions(other, base), archive.transcriptVersions(id))
    }

    @Test fun onlyChangingOldSlotOrRecordingIdentityInvalidatesReview() {
        archive.saveTranscript(id, base)
        archive.selectTranscript(preview(other))
        val back = archive.reviewPrevious(record, other)
        assertThrows(IllegalArgumentException::class.java) {
            archive.reviewPrevious(record.copy(displayName = "another.wav"), other)
        }
        val third = base.copy(segments = listOf(first.copy(text = "замена")))
        EncryptedArchiveStore(folder.root.toPath(), key).saveVersions(id, TranscriptVersions(other, third)) {}
        assertThrows(IllegalStateException::class.java) { archive.selectTranscript(back) }
        assertEquals(TranscriptVersions(other, third), archive.transcriptVersions(id))
    }

    @Test fun nestedTruncatedOrTrailingFramesCannotBeReadAsHistory() {
        val bytes = ByteArrayOutputStream().also {
            TranscriptCodec.writeVersions(TranscriptVersions(base, other), it) {}
        }.toByteArray()
        assertEquals(base, TranscriptCodec.read(bytes.inputStream()))
        val nested = bytes.clone().apply { this[7] = 4 }
        for (invalid in listOf(nested, bytes.copyOf(bytes.size - 1), bytes + 0.toByte())) {
            assertThrows(IOException::class.java) { TranscriptCodec.read(invalid.inputStream()) }
        }
    }
}
