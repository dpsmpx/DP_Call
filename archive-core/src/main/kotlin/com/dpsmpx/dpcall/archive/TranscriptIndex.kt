// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException

data class TranscriptHit(val recordingId: UUID, val startMs: Long, val endMs: Long, val text: String, val speaker: String?)

data class TranscriptSearchFilter(val recordingIds: Set<UUID>? = null, val phraseOnly: Boolean = false,
    val speakerNumber:Int? = null, val unknownSpeakerOnly:Boolean = false, val wordPrefixes: Boolean = false, val fuzzyEdits: Int = 0,
    val sort: TranscriptSort = TranscriptSort.RELEVANCE, val dateWindowMs: LongRange? = null) {
    init {
        require(!phraseOnly || !wordPrefixes)
        require(fuzzyEdits in 0..2 && (fuzzyEdits == 0 || (!phraseOnly && !wordPrefixes)))
        require(speakerNumber == null || speakerNumber in 1..SpeakerLabels.MAX_SPEAKERS)
        require(speakerNumber == null || !unknownSpeakerOnly)
    }

    internal fun accepts(row: TranscriptHit, dates: Map<UUID, Long>): Boolean {
        if (recordingIds != null && row.recordingId !in recordingIds) return false
        if (dateWindowMs != null && dates.getValue(row.recordingId) !in dateWindowMs) return false
        if (speakerNumber != null && SpeakerLabels.number(row.speaker) != speakerNumber) return false
        return !unknownSpeakerOnly || SpeakerLabels.number(row.speaker) == null
    }
}

/** Session-only inverted index, no plaintext index files. Whole-word AND with
 * phrase bonus, optionally followed by word-prefix or fuzzy matches. Not morphology, semantic retrieval or a persistent FTS engine. */
class TranscriptIndex internal constructor(private val guard: () -> Unit) {
    private val rows = ArrayList<TranscriptHit>()
    private val dates = HashMap<UUID, Long>()
    private val postings = HashMap<String,TranscriptPosting>()
    private var associations = 0L
    private var textUnits = 0L
    private var closed = false
    private fun checkAccess() { check(!closed); guard() }

    internal fun add(record: ArchiveRecording, transcript: LocalTranscript, cancelled: () -> Boolean) =
        add(record.id, transcript, record.transcriptSortTimeMs, cancelled)

    internal fun add(id: UUID, transcript: LocalTranscript, cancelled: () -> Boolean) =
        add(id, transcript, 0L, cancelled)

    private fun add(id: UUID, transcript: LocalTranscript, time: Long, cancelled: () -> Boolean) {
        checkAccess()
        if (transcript.segments.isNotEmpty()) dates[id] = time
        for (s in transcript.segments) {
            checkAccess()
            if (cancelled()) throw CancellationException("Index cancelled")
            if (rows.size >= 500_000) throw IllegalStateException("Session index capacity exceeded")
            val index = rows.size
            textUnits += s.text.length.toLong() + (s.speaker?.length ?: 0)
            if (textUnits > 32_000_000) throw IllegalStateException("Session index text capacity exceeded")
            rows.add(TranscriptHit(id,s.startMs,s.endMs,s.text,s.speaker))
            for (token in tokenSequence(s.text)) {
                if(postings.getOrPut(token){TranscriptPosting()}.add(index)&&++associations>5_000_000)
                    throw IllegalStateException("Session index posting capacity exceeded")
            }
        }
    }

    fun search(query: String, limit: Int = 50, filter: TranscriptSearchFilter = TranscriptSearchFilter(),
               cancelled: () -> Boolean = { false }): List<TranscriptHit> {
        checkAccess()
        require(query.length <= 512 && limit in 1..200)
        val queryTokens = tokens(query)
        val terms = queryTokens.distinct()
        if (terms.size !in 1..MAX_TERMS) return emptyList()
        val dated = if (filter.sort == TranscriptSort.RELEVANCE) null
            else TranscriptDateResults(limit, filter.sort, rows, dates)
        val fuzzy = if (filter.fuzzyEdits > 0) TranscriptFuzzy(terms, filter.fuzzyEdits) else null
        val expand = filter.wordPrefixes || fuzzy?.canExpand == true

        // Prefix and fuzzy masks include whole words. In date order visit each such row once,
        // even when an entire page of exact matches would have filled the relevance limit.
        val whole = if (dated != null && expand) emptyList()
            else searchWholeWords(queryTokens, terms, limit, filter, cancelled, dated)
        if (!expand || whole.size == limit) return whole

        fun checkpoint() {
            checkAccess()
            if (cancelled()) throw CancellationException("Search cancelled")
        }
        val seen = whole.toHashSet()
        val result = ArrayList<TranscriptHit>(limit)
        result.addAll(whole)
        fun collect(i: Int): Boolean {
            val row = rows[i]
            if (!filter.accepts(row, dates)) return false
            if (dated != null) dated.offer(i)
            else if (row !in seen) result.add(row)
            return result.size == limit
        }
        if (filter.wordPrefixes) visitPrefixes(terms, ::checkpoint, ::collect)
        else checkNotNull(fuzzy).visit(rows.size, postings, ::checkpoint, ::collect)
        checkpoint()
        return dated?.results() ?: result
    }

    /** Expand whole-word results in relevance order, or scan all matches in date order.
     * A token matching a longer prefix also satisfies its shorter prefixes. Removing
     * those leaves disjoint sorted ranges, so each dictionary entry visits at most
     * one posting list. At most one temporary 32-bit mask per indexed segment. */
    private fun visitPrefixes(
        terms: List<String>, checkpoint: () -> Unit, collect: (Int) -> Boolean
    ) {
        checkpoint()
        val sorted = terms.sorted()
        val prefixes = sorted.filterIndexed { i, term -> sorted.getOrNull(i + 1)?.startsWith(term) != true }
        val matches = IntArray(rows.size)
        val all = -1 ushr (Int.SIZE_BITS - prefixes.size)
        var steps = 0
        for ((word, posting) in postings) {
            if (steps++ % 128 == 0) checkpoint()
            val found = prefixes.binarySearch(word)
            // For a non-exact key, only the predecessor of the insertion point can match.
            val i = if (found >= 0) found else -found - 2
            if (i < 0 || !word.startsWith(prefixes[i])) continue
            val bit = 1 shl i
            for (j in 0 until posting.size) {
                if (steps++ % 128 == 0) checkpoint()
                val row = posting[j]
                matches[row] = matches[row] or bit
            }
        }
        for (i in matches.indices) {
            if (i % 128 == 0) checkpoint()
            if (matches[i] == all && collect(i)) break
        }
    }

    private fun searchWholeWords(
        queryTokens: List<String>, terms: List<String>, limit: Int,
        filter: TranscriptSearchFilter, cancelled: () -> Boolean, dated: TranscriptDateResults?
    ): List<TranscriptHit> {
        val sets = terms.map { postings[it] ?: return emptyList() }.sortedBy { it.size }
        val smallest=sets.first()
        val phrase = TranscriptPhrase(queryTokens)
        fun phraseMatches(text:String):Boolean{
            if(queryTokens.size==1)return true // posting membership already established
            var k=0
            for(token in tokenSequence(text)){
                checkAccess()
                if(cancelled())throw CancellationException("Search cancelled")
                k = phrase.advance(k, token)
                if(k==queryTokens.size)return true
            }
            return false
        }
        // Posting lists are strictly increasing by row ID. With only two score
        // buckets, the first limit rows in each bucket are sufficient. Keep
        // scanning (including authorization/cancellation/phrase checks) even
        // when full; do not change the existing error or access boundaries.
        val exact=IntArray(limit)
        val other=if(filter.phraseOnly)null else IntArray(limit)
        var exactCount=0
        var otherCount=0
        for (offset in 0 until smallest.size) {
            val i=smallest[offset]
            checkAccess()
            if(cancelled())throw CancellationException("Search cancelled")
            val row=rows[i]
            if (!filter.accepts(row, dates)) continue
            // The first posting already contains i.
            var matches=true
            for (j in 1 until sets.size) {
                if(!sets[j].contains(i)){matches=false;break}
            }
            if(!matches)continue
            checkAccess()
            if (dated != null) {
                if (!filter.phraseOnly || phraseMatches(row.text)) dated.offer(i)
            } else if(phraseMatches(row.text)){
                if(exactCount<limit)exact[exactCount++]=i
            }else if(other!=null&&otherCount<limit){
                other[otherCount++]=i
            }
        }
        if (dated != null) {
            checkAccess()
            if (cancelled()) throw CancellationException("Search cancelled")
            return dated.results()
        }
        val result=ArrayList<TranscriptHit>(minOf(limit,exactCount+otherCount))
        for(i in 0 until exactCount)result.add(rows[exact[i]])
        if(other!=null)for(i in 0 until minOf(otherCount,limit-exactCount))result.add(rows[other[i]])
        checkAccess()
        return result
    }
    fun close() { closed = true; rows.clear(); dates.clear(); postings.clear() }

    companion object {
        private val WORD = Regex("[\\p{L}\\p{N}]+")
        internal const val MAX_TERMS = 32
        internal fun normalize(value: String) = value.lowercase(Locale.ROOT).replace('ё','е')
        internal fun words(normalized: String) = WORD.findAll(normalized)
        private fun tokenSequence(value: String): Sequence<String> =
            words(normalize(value)).map { it.value }
        internal fun tokens(value: String): List<String> = tokenSequence(value).toList()
        internal fun validQuery(query: String) = tokens(query).distinct().size in 1..MAX_TERMS
    }
}
