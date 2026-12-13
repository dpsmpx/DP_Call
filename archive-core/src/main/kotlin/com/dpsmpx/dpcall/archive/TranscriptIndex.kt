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
        fun add(value: Int):Boolean {
            if(size>0&&values[size-1]==value)return false
            if (size == values.size) values = values.copyOf(size*2)
            values[size++] = value
            return true
        }
        fun contains(value: Int) = values.binarySearch(value,0,size) >= 0
        operator fun get(index:Int):Int=values[index]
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
            for (token in tokenSequence(s.text)) {
                if(postings.getOrPut(token){Posting()}.add(index)&&++associations>5_000_000)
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
        if (terms.isEmpty() || terms.size > 32) return emptyList()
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
            if(filter.recordingIds!=null&&row.recordingId !in filter.recordingIds)continue
            if(filter.speakerNumber!=null&&SpeakerLabels.number(row.speaker)!=filter.speakerNumber)continue
            if(filter.unknownSpeakerOnly&&SpeakerLabels.number(row.speaker)!=null)continue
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

    private fun tokenSequence(value:String):Sequence<String> =
        WORD.findAll(value.lowercase(Locale.ROOT).replace('ё','е')).map{it.value}
    private fun tokens(value:String):List<String> = tokenSequence(value).toList()
    companion object { private val WORD = Regex("[\\p{L}\\p{N}]+") }
}
