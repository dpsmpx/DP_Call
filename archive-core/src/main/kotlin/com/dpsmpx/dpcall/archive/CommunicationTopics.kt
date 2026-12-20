// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException

/** Session-only candidates. Each example is an exact quote from the newest contributing event. */
data class CommunicationTopic(
    val term: String, val events: Int, val recordingId: UUID, val displayName: String, val example: NoteEvidence
)

data class CommunicationTopicReport(
    val topics: List<CommunicationTopic>, val selectedEvents: Int, val coveredEvents: Int,
    val eligibleRecordings: Int, val visitedRecordings: Int, val missingText: Int, val readFailures: Int,
    val metadataFailures: Int, val peerUnavailable: Boolean, val limited: Boolean
)

internal object CommunicationTopics {
    const val MAX_RECORDINGS = 16
    const val MAX_TOPICS = 10

    private data class Source(val event: String, val startedAtMs: Long, val recording: ArchiveRecording)
    private class Count(val record: ArchiveRecording, val tag: RecordingLabelTagSource) {
        val events = mutableSetOf<String>()
    }

    /** Resolve the exact visible events against the entire current journal before reading any text.
     * Filtering the ownership index first could make another contact's ambiguous recording look unique. */
    fun analyze(window: CommunicationWindow, system: List<SystemCallEntry>, peers: List<PeerHistoryEntry>?,
                links: List<CallRecordingAssociation>, catalog: CatalogInspection,
                read: (UUID) -> LocalTranscript?, guard: () -> Unit = {}): CommunicationTopicReport {
        guard()
        require(system.size <= SystemCallHistory.MAX_ENTRIES && links.size <= CallRecordingAssociations.MAX_LINKS)
        require(window.rows.size <= SystemCallHistory.MAX_ENTRIES + ArchivedPeerHistory.MAX_VIEW)
        val valid = catalog.records.groupBy { it.id }.mapNotNull { (_, rows) -> rows.singleOrNull() }.associateBy { it.id }
        val calls = system.groupBy(SystemCallHistory::key)
        val byCall = links.groupBy { it.recordingId }.values.mapNotNull { it.singleOrNull() }.groupBy { it.callKey }
        val needsPeers = window.rows.any { it is UnifiedHistoryRow.Peer }
        val index = if (needsPeers && peers != null) PeerRecordingIndex(peers, catalog.records) else null
        val sources = mutableListOf<Source>()
        val seen = hashSetOf<UUID>()
        for (row in window.rows) {
            guard()
            val records = when (row) {
                is UnifiedHistoryRow.System -> {
                    val key = SystemCallHistory.key(row.entry)
                    if (calls[key]?.singleOrNull() != row.entry || row.links <= 0) continue
                    val current = byCall[key].orEmpty()
                    if (current.size != row.links) continue
                    current.mapNotNull { valid[it.recordingId]?.takeIf { record -> record.p2pOrigin == null } }
                }
                is UnifiedHistoryRow.Peer -> index?.recordings(row.entry).orEmpty().filter { valid[it.id] == it }
            }
            for (record in records) {
                guard()
                if (seen.add(record.id)) sources.add(Source(row.key, row.startedAtMs, record))
            }
        }
        sources.sortWith(compareByDescending<Source> { it.startedAtMs }.thenBy { it.recording.id })
        val covered = mutableSetOf<String>()
        val counts = mutableMapOf<String, Count>()
        var missing = 0
        var failed = 0
        var limited = sources.size > MAX_RECORDINGS
        val visited = sources.take(MAX_RECORDINGS)
        for ((event, _, record) in visited) {
            guard()
            val transcript = try {
                read(record.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                throw e
            } catch (_: Exception) {
                guard()
                failed++
                continue
            }
            guard()
            if (transcript == null) {
                missing++
                continue
            }
            val scan = RecordingLabelSuggestions.scanWithCoverage(transcript, guard)
            limited = limited || scan.limited
            if (scan.scanned == 0) {
                missing++
                continue
            }
            covered.add(event)
            for (tag in scan.suggestion?.tagSources.orEmpty()) {
                guard()
                require(QuestionEvidence.matches(transcript, tag.source))
                val key = RecordingLabelSuggestions.key(tag.tag)
                counts.getOrPut(key) { Count(record, tag) }.events.add(event)
            }
        }
        val topics = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Count>> { it.value.events.size }
            .thenBy { it.key }).take(MAX_TOPICS).map { (_, count) ->
            CommunicationTopic(count.tag.tag, count.events.size, count.record.id, count.record.displayName, count.tag.source)
        }
        guard()
        return CommunicationTopicReport(topics, window.rows.size, covered.size, sources.size, visited.size, missing,
            failed, catalog.metadataFailures, needsPeers && peers == null, limited || counts.size > MAX_TOPICS)
    }
}
