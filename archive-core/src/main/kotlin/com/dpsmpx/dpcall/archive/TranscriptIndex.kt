// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException

data class TranscriptHit(val recordingId: UUID, val startMs: Long, val endMs: Long, val text: String, val speaker: String?)

data class TranscriptSearchFilter(val recordingIds: Set<UUID>? = null, val phraseOnly: Boolean = false,
    val speakerNumber:Int? = null, val unknownSpeakerOnly:Boolean = false, val wordPrefixes: Boolean = false, val fuzzyEdits: Int = 0) {
    init {
        require(!phraseOnly || !wordPrefixes)
        require(fuzzyEdits in 0..2 && (fuzzyEdits == 0 || (!phraseOnly && !wordPrefixes)))
        require(speakerNumber == null || speakerNumber in 1..SpeakerLabels.MAX_SPEAKERS)
        require(speakerNumber == null || !unknownSpeakerOnly)
    }

    internal fun accepts(row: TranscriptHit): Boolean {
        if (recordingIds != null && row.recordingId !in recordingIds) return false
        if (speakerNumber != null && SpeakerLabels.number(row.speaker) != speakerNumber) return false
        return !unknownSpeakerOnly || SpeakerLabels.number(row.speaker) == null
    }
}

/** Session-only inverted index, no plaintext index files. Whole-word AND with
 * phrase bonus, optionally followed by word-prefix or fuzzy matches. Not morphology, semantic retrieval or a persistent FTS engine. */
class TranscriptIndex internal constructor(private val guard: () -> Unit) {
    private val rows = ArrayList<TranscriptHit>()
    private val postings = HashMap<String,TranscriptPosting>()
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
        val whole = searchWholeWords(queryTokens, terms, limit, filter, cancelled)
        if (whole.size == limit) return whole
        if (filter.wordPrefixes) return appendPrefixMatches(whole, terms, limit, filter, cancelled)
        if (filter.fuzzyEdits == 0) return whole
        return TranscriptFuzzy(terms, filter.fuzzyEdits).append(whole, limit, filter, rows, postings) {
            checkAccess()
            if (cancelled()) throw CancellationException("Search cancelled")
        }
    }

    /** Keep whole-word ranking intact. Expand only if there are still free slots.
     * A token matching a longer prefix also satisfies its shorter prefixes. Removing
     * those leaves disjoint sorted ranges, so each dictionary entry visits at most
     * one posting list. At most one temporary 32-bit mask per indexed segment. */
    private fun appendPrefixMatches(
        whole: List<TranscriptHit>, terms: List<String>, limit: Int,
        filter: TranscriptSearchFilter, cancelled: () -> Boolean
    ): List<TranscriptHit> {
        fun checkpoint() {
            checkAccess()
            if (cancelled()) throw CancellationException("Search cancelled")
        }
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
        // Every whole-word result is already present because that pass did not fill the limit.
        val seen = whole.toHashSet()
        val result = ArrayList<TranscriptHit>(limit)
        result.addAll(whole)
        for (i in matches.indices) {
            if (i % 128 == 0) checkpoint()
            if (matches[i] != all) continue
            val row = rows[i]
            if (filter.accepts(row) && row !in seen) {
                result.add(row)
                if (result.size == limit) break
            }
        }
        checkpoint()
        return result
    }

    private fun searchWholeWords(
        queryTokens: List<String>, terms: List<String>, limit: Int,
        filter: TranscriptSearchFilter, cancelled: () -> Boolean
    ): List<TranscriptHit> {
        val sets = terms.map { postings[it] ?: return emptyList() }.sortedBy { it.size }
        val smallest=sets.first()
        val prefix=IntArray(queryTokens.size)
        for(i in 1 until queryTokens.size){
            var k=prefix[i-1]
            while(k>0&&queryTokens[i]!=queryTokens[k])k=prefix[k-1]
            if(queryTokens[i]==queryTokens[k])k++
            prefix[i]=k
        }
        fun phraseMatches(text:String):Boolean{
            if(queryTokens.size==1)return true // posting membership already established
            var k=0
            for(token in tokenSequence(text)){
                checkAccess()
                if(cancelled())throw CancellationException("Search cancelled")
                while(k>0&&token!=queryTokens[k])k=prefix[k-1]
                if(token==queryTokens[k])k++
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
            if (!filter.accepts(row)) continue
            // The first posting already contains i.
            var matches=true
            for (j in 1 until sets.size) {
                if(!sets[j].contains(i)){matches=false;break}
            }
            if(!matches)continue
            checkAccess()
            if(phraseMatches(row.text)){
                if(exactCount<limit)exact[exactCount++]=i
            }else if(other!=null&&otherCount<limit){
                other[otherCount++]=i
            }
        }
        val result=ArrayList<TranscriptHit>(minOf(limit,exactCount+otherCount))
        for(i in 0 until exactCount)result.add(rows[exact[i]])
        if(other!=null)for(i in 0 until minOf(otherCount,limit-exactCount))result.add(rows[other[i]])
        checkAccess()
        return result
    }
    fun close() { closed = true; rows.clear(); postings.clear() }

    companion object {
        private val WORD = Regex("[\\p{L}\\p{N}]+")
        private const val MAX_TERMS = 32
        private fun tokenSequence(value: String): Sequence<String> =
            WORD.findAll(value.lowercase(Locale.ROOT).replace('ё','е')).map { it.value }
        private fun tokens(value: String): List<String> = tokenSequence(value).toList()
        internal fun validQuery(query: String) = tokens(query).distinct().size in 1..MAX_TERMS
    }
}
