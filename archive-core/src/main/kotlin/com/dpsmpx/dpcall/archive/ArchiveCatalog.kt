// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

/** Initial metadata-only filter; no transcript search is implied. */
object ArchiveCatalog {
    private val whitespace = Regex("\\s+")
    private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace('ё','е')
    internal fun nameMatcher(query: String): (ArchiveRecording) -> Boolean {
        val terms = normalize(query).trim().split(whitespace).filter { it.isNotEmpty() }
        return { row -> normalize(row.displayName).let { name -> terms.all { it in name } } }
    }
    fun filter(records: List<ArchiveRecording>, query: String): List<ArchiveRecording> {
        if (query.isBlank()) return records
        return records.filter(nameMatcher(query))
    }
    /** Keep only recordings referenced by visible hits; duplicate IDs retain associateBy's last-wins behavior. */
    fun recordsForHits(records: List<ArchiveRecording>, hits: List<TranscriptHit>): Map<java.util.UUID,ArchiveRecording> {
        if (hits.isEmpty() || records.isEmpty()) return emptyMap()
        val wanted = HashSet<java.util.UUID>()
        for (hit in hits) wanted.add(hit.recordingId)
        val result = HashMap<java.util.UUID,ArchiveRecording>()
        for (record in records) if (record.id in wanted) result[record.id] = record
        return result
    }
}
