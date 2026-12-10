// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException

data class TranscriptHit(val recordingId: UUID, val startMs: Long, val endMs: Long, val text: String, val speaker: String?)

data class TranscriptSearchFilter(val recordingIds: Set<UUID>? = null, val phraseOnly: Boolean = false,
    val speakerNumber:Int? = null, val unknownSpeakerOnly:Boolean = false) {
    init { require(speakerNumber==null || speakerNumber in 1..SpeakerLabels.MAX_SPEAKERS); require(speakerNumber==null || !unknownSpeakerOnly) }
}

/** Session-only inverted index, no plaintext index files. Exact whole-word AND,
 * phrase match bonus. Not morphology, semantic retrieval or a persistent FTS engine. */
class TranscriptIndex internal constructor(private val guard: () -> Unit) {
    private val rows = ArrayList<TranscriptHit>()
    private class Posting {
        private var values = IntArray(4)
        var size = 0; private set
        fun add(value: Int) {
            if (size == values.size) values = values.copyOf(size*2)
            values[size++] = value
        }
        fun contains(value: Int) = values.binarySearch(value,0,size) >= 0
        fun sequence() = sequence { for (i in 0 until size) yield(values[i]) }
    }
    private val postings = HashMap<String,Posting>()
    private var associations = 0L
    private var textUnits = 0L
    private var closed = false
    private fun checkAccess() { check(!closed); guard() }

    internal fun add(id: UUID, transcript: LocalTranscript, cancelled: () -> Boolean) {
        checkAccess()
        for (s in transcript.segments) {
            checkAccess()
            if (cancelled()) throw CancellationException("Index cancelled")
            if (rows.size >= 500_000) throw IllegalStateException("Session index capacity exceeded")
            val index = rows.size
            textUnits += s.text.length.toLong() + (s.speaker?.length ?: 0)
            if (textUnits > 32_000_000) throw IllegalStateException("Session index text capacity exceeded")
            rows.add(TranscriptHit(id,s.startMs,s.endMs,s.text,s.speaker))
            for (token in tokens(s.text).toSet()) {
                if (++associations > 5_000_000) throw IllegalStateException("Session index posting capacity exceeded")
                postings.getOrPut(token) { Posting() }.add(index)
            }
        }
    }

    fun search(query: String, limit: Int = 50, filter: TranscriptSearchFilter = TranscriptSearchFilter(),
               cancelled: () -> Boolean = { false }): List<TranscriptHit> {
        checkAccess()
        require(query.length <= 512 && limit in 1..200)
        val queryTokens = tokens(query)
        val terms = queryTokens.distinct()
        if (terms.isEmpty() || terms.size > 32) return emptyList()
        val sets = terms.map { postings[it] ?: return emptyList() }.sortedBy { it.size }
        val candidates = sets.first().sequence().filter { i ->
            checkAccess()
            if (cancelled()) throw CancellationException("Search cancelled")
            (filter.recordingIds == null || rows[i].recordingId in filter.recordingIds) &&
                (filter.speakerNumber==null || SpeakerLabels.number(rows[i].speaker)==filter.speakerNumber) &&
                (!filter.unknownSpeakerOnly || SpeakerLabels.number(rows[i].speaker)==null) && sets.all { it.contains(i) }
        }
        val phrase = " " + queryTokens.joinToString(" ") + " "
        val best = java.util.PriorityQueue<Pair<Int,Int>>(compareBy<Pair<Int,Int>> { it.first }.thenByDescending { it.second })
        for (i in candidates) {
            checkAccess()
            val score = if ((" " + tokens(rows[i].text).joinToString(" ") + " ").contains(phrase)) 1 else 0
            if (filter.phraseOnly && score == 0) continue
            val candidate = score to i
            if (best.size < limit) best.add(candidate)
            else if (best.comparator().compare(candidate,best.peek()) > 0) { best.poll(); best.add(candidate) }
        }
        val result = best.sortedWith(compareByDescending<Pair<Int,Int>> { it.first }.thenBy { it.second }).map { rows[it.second] }
        checkAccess()
        return result
    }
    fun close() { closed = true; rows.clear(); postings.clear() }

    private fun tokens(value: String): List<String> =
        WORD.findAll(value.lowercase(Locale.ROOT).replace('ё','е')).map { it.value }.toList()
    companion object { private val WORD = Regex("[\\p{L}\\p{N}]+") }
}
