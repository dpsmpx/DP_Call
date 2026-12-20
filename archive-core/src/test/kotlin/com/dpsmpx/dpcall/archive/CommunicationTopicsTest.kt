// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CommunicationTopicsTest {
    @get:Rule val folder = TemporaryFolder()
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val now = Instant.parse("2026-03-30T12:00:00Z")
    private val time = now.minusSeconds(60).toEpochMilli()
    private val call = SystemCallEntry(1, time, 30, SystemCallKind.INCOMING, "9001")
    private val journal = UUID.randomUUID()
    private val peer = PeerHistoryEntry("A".repeat(52), "Alice", true, PeerHistoryOutcome.ANSWERED,
        time + 1, 15, listOf(journal.toString()))
    private fun record(lane: PcmDirection? = null) = ArchiveRecording(UUID.randomUUID(), "9001.wav", 9,
        "a".repeat(64), 100, null, lane?.let { P2pRecordingOrigin(journal, it) })
    private val file = record()
    private val local = record(PcmDirection.LOCAL)
    private val remote = record(PcmDirection.REMOTE)
    private fun link(rec: ArchiveRecording, entry: SystemCallEntry = call) =
        CallRecordingAssociation(SystemCallHistory.key(entry), rec.id, 1)
    private val model = AsrModel("mock", "1", "test", "test", "a".repeat(64), 1)
    private fun text(vararg lines: String) = LocalTranscript(model, lines.mapIndexed { i, line ->
        TranscriptSegment(i * 500L, i * 500L + 400, line)
    })
    private val contract = text("  Договор готов  ", "Проверь договор")
    private val systemRow = UnifiedHistoryRow.System(call, "Alice", 1)
    private val peerRow = UnifiedHistoryRow.Peer(peer, 0)
    private fun select(vararg rows: UnifiedHistoryRow) =
        CommunicationStats.select(rows.toList(), CommunicationPeriod.ALL, now, zone)

    private fun report(window: CommunicationWindow = select(systemRow, peerRow),
        calls: List<SystemCallEntry> = listOf(call), peers: List<PeerHistoryEntry>? = listOf(peer),
        links: List<CallRecordingAssociation> = listOf(link(file)), files: List<ArchiveRecording> = listOf(file, local, remote),
        guard: () -> Unit = {}, read: (UUID) -> LocalTranscript? = { contract }) =
        CommunicationTopics.analyze(window, calls, peers, links, CatalogInspection(files, 0), read, guard)

    @Test fun oneVotePerEventEvenWithTwoLanesAndMultipleFiles() {
        val second = record()
        val r = report(select(systemRow.copy(links = 2), peerRow),
            links = listOf(link(file), link(second)), files = listOf(remote, second, file, local)) {
            if (it == local.id || it == remote.id) text("ДОГОВОР сегодня", "договор") else contract
        }
        assertEquals(2, r.selectedEvents)
        assertEquals(2, r.coveredEvents)
        assertEquals(4, r.visitedRecordings)
        val topic = r.topics.single()
        assertEquals(2, topic.events)
        assertEquals("ДОГОВОР", topic.term)
        assertEquals(minOf(local.id, remote.id), topic.recordingId)
        assertEquals("ДОГОВОР сегодня", topic.example.quote)
        assertEquals(400L, topic.example.endMs)
    }

    @Test fun windowUsesSamePeriodScopeAndFiltersAsDisplayedTotals() {
        val start = now.atZone(zone).toLocalDate().minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = listOf(call.copy(startedAtMs=start), call.copy(startedAtMs=start-1),
            call.copy(providerId=3, number="90012"), call.copy(providerId=4, kind=SystemCallKind.MISSED),
            call.copy(startedAtMs=now.toEpochMilli()+1))
        val files = rows.map { record() }
        val links = rows.zip(files).map { (entry, rec) -> link(rec, entry) }
        val history = UnifiedCallHistory(rows, listOf(peer), SystemHistoryDirectory(), SystemHistoryDirectory.linkCounts(links))
        val visible = history.filter(HistorySource.SYSTEM, HistoryType.INCOMING, "900", true,
            HistoryContactScope.create(peer.code, listOf("9001"))!!)
        val window = CommunicationStats.select(visible, CommunicationPeriod.DAYS_7, now, zone)
        val stats = CommunicationStats.calculate(window)
        val read = arrayListOf<UUID>()
        val r = report(window,rows,links=links,files=files) { read.add(it); contract }
        assertEquals(1, stats.invalidTime)
        assertEquals(1, stats.outsidePeriod)
        assertEquals(1, stats.events)
        assertEquals(stats.events, r.selectedEvents)
        assertEquals(listOf(files.first().id), read)
    }

    @Test fun staleCallHiddenLinksAndMisattributedFilesAreExcludedBeforeReading() {
        val noRead: (UUID) -> LocalTranscript? = { error("Unexpected transcript read") }
        val w = select(systemRow)
        val results = listOf(
            report(w,calls=listOf(call.copy(number="9002")),read=noRead),
            report(w,calls=listOf(call,call),read=noRead),
            report(w,links=listOf(link(file),link(file)),read=noRead),
            report(w,links=listOf(link(local)),read=noRead),
            report(w,files=listOf(file,file),read=noRead),
            report(w,links=emptyList(),read=noRead),
            report(select(systemRow.copy(links=0)),read=noRead)
        )
        assertTrue(results.all { it.visitedRecordings == 0 && it.topics.isEmpty() })
    }

    @Test fun ownershipMustBeUniqueOutsideVisibleRowsToo() {
        val duplicateOwner = peer.copy(code="B".repeat(52))
        val w = select(peerRow)
        assertEquals(0, report(w,peers=listOf(peer,duplicateOwner)).eligibleRecordings)
        assertEquals(0, report(w,files=listOf(local,local,record(PcmDirection.LOCAL))).eligibleRecordings)
        assertEquals(0, report(w,peers=listOf(duplicateOwner)).eligibleRecordings)
        assertEquals(0, report(w,peers=null).eligibleRecordings)
        assertTrue(report(w,peers=null).peerUnavailable)
        assertFalse(report(select(systemRow),peers=null).peerUnavailable)
    }

    @Test fun emptyMissingAndDamagedSourcesDoNotHidePartialCoverage() {
        val w = select(systemRow, peerRow)
        val r = CommunicationTopics.analyze(w, listOf(call), listOf(peer), listOf(link(file)),
            CatalogInspection(listOf(file, local, remote), 2), read = { id ->
                when (id) {
                    local.id -> throw IOException()
                    remote.id -> null
                    else -> contract
                }
            })
        assertEquals(3, r.visitedRecordings)
        assertEquals(1, r.coveredEvents)
        assertEquals(1, r.missingText)
        assertEquals(1, r.readFailures)
        assertEquals(2, r.metadataFailures)
        assertEquals(1, r.topics.single().events)
        assertEquals("  Договор готов  ", r.topics.single().example.quote)
        assertTrue(QuestionEvidence.matches(contract, r.topics.single().example))
        assertEquals(0, report { text() }.coveredEvents)
    }

    @Test fun repeatedWithinOneSegmentOrAcrossSeparateFilesIsInsufficient() {
        val r = report { text("договор договор договор", "спасибо") }
        assertEquals(2, r.coveredEvents)
        assertTrue(r.topics.isEmpty())
        assertFalse(r.limited)
    }

    @Test fun skippedTextDisclosedEvenWithoutAnySuggestions() {
        val r = report { text("а".repeat(RussianConversationNotes.MAX_QUOTE_CHARS+1)) }
        assertTrue(r.topics.isEmpty())
        assertTrue(r.limited)
        assertEquals(0, r.coveredEvents)
        assertEquals(3, r.missingText)
    }

    @Test fun newestFirstWithBoundedReadsAndStableRanking() {
        val calls = List(20) { call.copy(providerId=it.toLong(),startedAtMs=time+it) }
        val files = calls.map { record() }
        val links = calls.zip(files).map { (entry, rec) -> link(rec,entry) }
        val w = select(*calls.map { UnifiedHistoryRow.System(it,null,1) }.toTypedArray())
        val read = arrayListOf<UUID>()
        val r = report(w,calls,links=links.reversed(),files=files) {
            read.add(it)
            val word = "Проект" + ('а' + files.indexOfFirst { file -> file.id == it })
            text("$word договор", "$word договор")
        }
        assertEquals(files.takeLast(16).reversed().map { it.id }, read)
        assertEquals(20, r.selectedEvents)
        assertEquals(20, r.eligibleRecordings)
        assertEquals(16, r.coveredEvents)
        assertTrue(r.limited)
        assertEquals(10, r.topics.size)
        assertEquals("договор", r.topics.first().term)
        assertEquals(16, r.topics.first().events)
        assertEquals("Проектд", r.topics[1].term)
    }

    @Test fun cancellationAndRevocationPropagateInsteadOfReturningPartialResults() {
        assertThrows(CancellationException::class.java) { report { throw CancellationException() } }
        assertThrows(SecurityException::class.java) { report { throw SecurityException() } }
        var started = false
        assertThrows(CancellationException::class.java) {
            report(guard = { if (started) throw CancellationException() }) { started=true; contract }
        }
    }

    @Test fun archiveRechecksLinksAndCurrentTextAndDoesNotSaveLabels() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val archive = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val rec = (archive.import(AudioSource("call.wav") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added).recording
        archive.importSystemHistory(listOf(call))
        archive.linkSystemCallRecording(SystemCallHistory.key(call), rec.id, 1)
        archive.saveTranscript(rec.id, contract)
        val w = select(systemRow)
        val example = archive.communicationTopics(w,null).topics.single().example
        assertTrue(archive.recordingLabels().isEmpty())
        assertTrue(archive.tasks().tasks.isEmpty())
        archive.correctTranscript(rec.id, example.index, example.fingerprint, "Уже готов")
        assertTrue(archive.communicationTopics(w,null).topics.isEmpty())
        archive.unlinkSystemCallRecording(SystemCallHistory.key(call), rec.id)
        assertEquals(0, archive.communicationTopics(w,null).visitedRecordings)
        assertThrows(CancellationException::class.java) { archive.communicationTopics(w,null) { true } }
        archive.revoke()
        assertThrows(SecurityException::class.java) { archive.communicationTopics(w,null) }
    }
}
