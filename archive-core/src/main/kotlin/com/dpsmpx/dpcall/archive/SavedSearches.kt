// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.Collections
import java.util.UUID

/** An explicitly saved search form. No hits, timestamps, navigation state or search history. */
data class SavedSearch(val id: UUID, val input: ArchiveSearchInput) {
    init { require(SavedSearches.valid(input)) }
    override fun toString() = "SavedSearch($id)"
}

object SavedSearches {
    const val MAX_ENTRIES = 32

    private fun singleLine(value: String) = value.none { it.isISOControl() || it == '\u2028' || it == '\u2029' } &&
        value.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == value

    fun valid(input: ArchiveSearchInput) = singleLine(input.query) && singleLine(input.fileQuery) &&
        TranscriptIndex.validQuery(input.query)

    internal fun validate(rows: List<SavedSearch>, guard: () -> Unit) {
        guard()
        require(rows.size <= MAX_ENTRIES)
        val ids = HashSet<UUID>()
        val inputs = HashSet<ArchiveSearchInput>()
        for (row in rows) {
            guard()
            require(ids.add(row.id) && inputs.add(row.input))
        }
        guard()
    }

    internal fun update(rows: List<SavedSearch>, add: ArchiveSearchInput?, remove: SavedSearch?,
                        guard: () -> Unit): List<SavedSearch> {
        require((add == null) != (remove == null))
        validate(rows, guard)
        val next = if (add != null) {
            require(rows.size < MAX_ENTRIES)
            listOf(SavedSearch(UUID.randomUUID(), add)) + rows
        } else {
            // A stale confirmation must not delete an identical query saved again later.
            require(remove in rows)
            rows.filterNot { it == remove }
        }
        validate(next, guard)
        return Collections.unmodifiableList(next)
    }
}

internal object SavedSearchCodec {
    // At most 32 entries with 768 UTF-16 code units each (3 bytes/unit in modified UTF-8).
    const val MAX_BYTES = 80 * 1024
    private const val ORIGINAL = 1
    private const val WITH_PREFIX = 2
    private const val WITH_FUZZY = 3
    private const val WITH_SORT = 4
    private const val WITH_DATES = 5
    private const val WITH_LABELS = 6
    private const val WITH_SOURCE = 7
    // Outside the supported four-digit calendar years.
    private const val NO_DATE = Int.MIN_VALUE

    private fun readDate(data: DataInputStream): LocalDate? {
        val day = data.readInt()
        return if (day == NO_DATE) null else LocalDate.ofEpochDay(day.toLong())
    }

    private fun versionFor(rows: List<SavedSearch>) = when {
        rows.any { it.input.source != TranscriptSource.ALL } -> WITH_SOURCE
        rows.any { it.input.includeLabels } -> WITH_LABELS
        rows.any { it.input.dateRange.active } -> WITH_DATES
        rows.any { it.input.sort != TranscriptSort.RELEVANCE } -> WITH_SORT
        rows.any { it.input.fuzzyEdits > 0 } -> WITH_FUZZY
        rows.any { it.input.wordPrefixes } -> WITH_PREFIX
        else -> ORIGINAL
    }

    fun write(rows: List<SavedSearch>, output: OutputStream, guard: () -> Unit) {
        SavedSearches.validate(rows, guard)
        val out = DataOutputStream(output)
        // Keep the M142 format whenever every saved form is representable in it.
        val version = versionFor(rows)
        out.writeInt(version)
        out.writeInt(rows.size)
        for ((id, input) in rows) {
            guard()
            out.writeLong(id.mostSignificantBits)
            out.writeLong(id.leastSignificantBits)
            out.writeUTF(input.query)
            out.writeByte(when {
                input.fuzzyEdits > 0 -> 2 + input.fuzzyEdits
                input.wordPrefixes -> 2
                input.phraseOnly -> 1
                else -> 0
            })
            out.writeUTF(input.fileQuery)
            out.writeInt(input.speaker)
            if (version >= WITH_SORT) out.writeByte(input.sort.wireId)
            if (version >= WITH_DATES) {
                out.writeInt(input.dateRange.from?.toEpochDay()?.toInt() ?: NO_DATE)
                out.writeInt(input.dateRange.through?.toEpochDay()?.toInt() ?: NO_DATE)
            }
            if (version >= WITH_LABELS) out.writeBoolean(input.includeLabels)
            if (version >= WITH_SOURCE) out.writeByte(input.source.wireId)
        }
        out.flush()
        guard()
    }

    fun read(input: InputStream, guard: () -> Unit): List<SavedSearch> {
        guard()
        val data = DataInputStream(input)
        val version = data.readInt()
        require(version in ORIGINAL..WITH_SOURCE)
        val count = data.readInt()
        require(count in 0..SavedSearches.MAX_ENTRIES)
        val rows = List(count) {
            guard()
            val id = UUID(data.readLong(), data.readLong())
            val query = data.readUTF()
            val mode = data.readUnsignedByte()
            require(mode in 0..1 || (version >= WITH_PREFIX && mode == 2) ||
                (version >= WITH_FUZZY && mode in 3..4))
            val file = data.readUTF()
            val speaker = data.readInt()
            val sort = if (version >= WITH_SORT) {
                val code = data.readUnsignedByte()
                requireNotNull(TranscriptSort.entries.find { it.wireId == code })
            } else TranscriptSort.RELEVANCE
            val dates = if (version >= WITH_DATES) TranscriptDateRange(readDate(data), readDate(data))
                else TranscriptDateRange()
            val includeLabels = version >= WITH_LABELS && when (data.readUnsignedByte()) {
                0 -> false
                1 -> true
                else -> throw IllegalArgumentException("Invalid label filter")
            }
            val source = if (version >= WITH_SOURCE) {
                val code = data.readUnsignedByte()
                requireNotNull(TranscriptSource.entries.find { it.wireId == code })
            } else TranscriptSource.ALL
            SavedSearch(id, ArchiveSearchInput(query, mode == 1, file, speaker,
                wordPrefixes = mode == 2, fuzzyEdits = (mode - 2).coerceAtLeast(0), sort = sort, dateRange = dates,
                includeLabels = includeLabels, source = source))
        }
        require(version == versionFor(rows))
        require(data.read() == -1)
        SavedSearches.validate(rows, guard)
        return Collections.unmodifiableList(rows)
    }
}
