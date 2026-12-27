// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptSourceSearchTest {
    @get:Rule val folder = TemporaryFolder()
    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val root by lazy { folder.root.toPath() }
    private var clock = 0L
    private fun open() = AuthorizedArchive(EncryptedArchiveStore(root, secret) { ++clock },
        ArchiveSessionPolicy({ 0L }).apply { authenticated() })
    private val archive by lazy { open() }
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val day = LocalDate.of(2024, 2, 29)
    private val call = SystemCallEntry(1, noon(day), 12, SystemCallKind.INCOMING, "9001")
    private val key = SystemCallHistory.key(call)
    private val input = ArchiveSearchInput("срок оплаты")
    private fun noon(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun add(id: Int, name: String = "$id.wav", date: LocalDate = day,
                    speaker: String? = null, line: String = "Срок оплаты", count: Int = 1): ArchiveRecording {
        val record = (archive.import(AudioSource(name, modifiedAtMs = noon(date)) {
            ByteArrayInputStream(byteArrayOf(id.toByte()))
        }) as ImportResult.Added).recording
        archive.saveTranscript(record.id, LocalTranscript(model, List(count) {
            TranscriptSegment(it * 10L, it * 10L + 9, line, speaker)
        }))
        return record
    }

    private fun peerTracks(): List<ArchiveRecording> {
        val journal = archive.prepareRecording({ true }, { 0L }).use {
            it.append(PcmFrame(PcmDirection.LOCAL, 0, 16000, 1, 160, 320), ByteArray(320) { 42 })
            it.append(PcmFrame(PcmDirection.REMOTE, 0, 16000, 1, 160, 320), ByteArray(320) { 17 })
            it.finish(0)
        }
        return listOf(PcmDirection.LOCAL, PcmDirection.REMOTE).map { lane ->
            val record = (archive.importPendingRecording(journal, lane).second as ImportResult.Added).recording
            archive.saveTranscript(record.id, LocalTranscript(model, listOf(TranscriptSegment(1, 2, "Срок оплаты"))))
            record
        }
    }

    private fun link(record: ArchiveRecording) {
        archive.importSystemHistory(listOf(call))
        archive.linkSystemCallRecording(key, record.id, 1000)
    }

    private fun ids(source: TranscriptSource, active: AuthorizedArchive = archive): Set<UUID> =
        active.searchAvailableTranscripts(input.copy(source = source)).hits.map { it.recordingId }.toSet()

    @Test fun distinguishesBothP2pTracksFromLookalikeFilesAndLinkedRecordingsAfterReopen() {
        val peer = peerTracks()
        val fake = add(1, peer.first().displayName)
        val ordinary = add(2, "9001.wav")
        val system = add(3)
        link(system)
        archive.revoke()
        val reopened = open()
        assertEquals(peer.map { it.id }.toSet(), ids(TranscriptSource.P2P, reopened))
        assertEquals(setOf(system.id), ids(TranscriptSource.SYSTEM, reopened))
        assertEquals(setOf(fake.id, ordinary.id), ids(TranscriptSource.UNLINKED, reopened))
        assertEquals(5, ids(TranscriptSource.ALL, reopened).size)
    }

    @Test fun currentLinksAreResolvedEveryTimeOnTheSameIndex() {
        val first = add(1)
        val second = add(2)
        assertTrue(ids(TranscriptSource.SYSTEM).isEmpty())
        assertEquals(setOf(first.id, second.id), ids(TranscriptSource.UNLINKED))
        link(first)
        assertEquals(setOf(first.id), ids(TranscriptSource.SYSTEM))
        assertEquals(setOf(second.id), ids(TranscriptSource.UNLINKED))
        link(second)
        assertEquals(setOf(first.id, second.id), ids(TranscriptSource.SYSTEM))
        assertTrue(ids(TranscriptSource.UNLINKED).isEmpty())
        archive.unlinkSystemCallRecording(key, first.id)
        assertEquals(setOf(first.id), ids(TranscriptSource.UNLINKED))
        assertEquals(setOf(second.id), ids(TranscriptSource.SYSTEM))
    }

    @Test fun intersectsSourceWithLabelsDatesSpeakerAndFileNameBeforeRanking() {
        val target = add(1, "цель.wav", speaker = "speaker-1", line = "Сроки оплаты")
        val wrongDay = add(2, date = day.minusDays(1), speaker = "speaker-1")
        val wrongSpeaker = add(3)
        val wrongTitle = add(4, speaker = "speaker-1")
        val wrongSource = add(5, speaker = "speaker-1", count = 250)
        for (record in listOf(target, wrongDay, wrongSpeaker, wrongTitle)) link(record)
        for (record in listOf(target, wrongDay, wrongSpeaker, wrongSource)) {
            archive.updateRecordingLabel(record, null, RecordingLabelDraft("", listOf("Проект")))
        }
        val request = input.copy(fileQuery = "проект", includeLabels = true, speaker = 1,
            dateRange = TranscriptDateRange(day, day), source = TranscriptSource.SYSTEM)
        for (order in TranscriptSort.entries) {
            for (form in listOf(request.copy(wordPrefixes = true), request.copy(fuzzyEdits = 1))) {
                val report = archive.searchAvailableTranscripts(form.copy(sort = order), limit = 1)
                assertEquals(target.id, report.hits.single().recordingId)
                assertEquals(setOf(target.id), report.labels.keys)
            }
        }
        assertTrue(archive.searchAvailableTranscripts(request.copy(phraseOnly = true)).hits.isEmpty())
        val byName = request.copy(fileQuery = "цель", includeLabels = false, wordPrefixes = true)
        assertEquals(target.id, archive.searchAvailableTranscripts(byName).hits.single().recordingId)
        assertTrue(archive.searchAvailableTranscripts(byName.copy(source = TranscriptSource.UNLINKED)).hits.isEmpty())
    }

    @Test fun unreadableLinksOrHistoryBlockOnlyQueriesThatNeedThem() {
        val peer = peerTracks()
        val system = add(1)
        link(system)
        val ordinary = add(2)
        for (name in listOf("system-call-links.enc", "system-call-history.enc")) {
            val file = root.resolve(name)
            val original = Files.readAllBytes(file)
            val damaged = original.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
            Files.write(file, damaged)
            for (source in listOf(TranscriptSource.SYSTEM, TranscriptSource.UNLINKED)) {
                assertThrows(SearchLinksUnavailableException::class.java) { ids(source) }
            }
            assertEquals(4, ids(TranscriptSource.ALL).size)
            assertEquals(peer.map { it.id }.toSet(), ids(TranscriptSource.P2P))
            assertArrayEquals(damaged, Files.readAllBytes(file))
            Files.write(file, original)
            assertEquals(setOf(ordinary.id), ids(TranscriptSource.UNLINKED))
            assertEquals(setOf(system.id), ids(TranscriptSource.SYSTEM))
        }
    }

    @Test fun missingCallHistoryDoesNotConvertExistingLinksToUnlinked() {
        link(add(1))
        Files.delete(root.resolve("system-call-history.enc"))
        assertThrows(SearchLinksUnavailableException::class.java) { ids(TranscriptSource.UNLINKED) }
        assertThrows(SearchLinksUnavailableException::class.java) { ids(TranscriptSource.SYSTEM) }
        assertEquals(1, ids(TranscriptSource.ALL).size)
    }

    @Test fun sourceOnlyDoesNotReadLabelsAndPreservesPartialTranscriptCoverage() {
        val good = add(1)
        val bad = add(2)
        link(good)
        link(bad)
        Files.write(root.resolve("recording-labels.enc"), byteArrayOf(1))
        Files.write(root.resolve(bad.id.toString()).resolve("transcript.enc"), byteArrayOf(1))
        val report = archive.searchAvailableTranscripts(input.copy(source = TranscriptSource.SYSTEM, includeLabels = true))
        assertEquals(1, report.transcriptFailures)
        assertEquals(good.id, report.hits.single().recordingId)
        assertTrue(report.labels.isEmpty())
    }

    @Test fun cancellationAndRevocationStayDistinctFromUnavailableLinks() {
        link(add(1))
        val request = input.copy(source = TranscriptSource.SYSTEM)
        var calls = 0
        assertThrows(CancellationException::class.java) {
            archive.searchAvailableTranscripts(request) { ++calls == 5 }
        }
        assertEquals(1, archive.searchAvailableTranscripts(request).hits.size)
        calls = 0
        assertThrows(SecurityException::class.java) {
            archive.searchAvailableTranscripts(request) { if (++calls == 5) archive.revoke(); false }
        }
        assertThrows(SecurityException::class.java) { archive.searchAvailableTranscripts(request) { true } }
    }
}
