// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.time.ZoneId

/** Session-only by default. Only an explicit save writes these fields to the encrypted archive. */
data class ArchiveSearchInput(
    val query: String = "", val phraseOnly: Boolean = false, val fileQuery: String = "",
    val speaker: Int = 0, val wordPrefixes: Boolean = false, val fuzzyEdits: Int = 0,
    val sort: TranscriptSort = TranscriptSort.RELEVANCE,
    val dateRange: TranscriptDateRange = TranscriptDateRange(),
    val includeLabels: Boolean = false
) {
    init {
        require(query.length <= 512 && fileQuery.length <= 256 && speaker in -1..SpeakerLabels.MAX_SPEAKERS)
        require(!phraseOnly || !wordPrefixes)
        require(fuzzyEdits in 0..2 && (fuzzyEdits == 0 || (!phraseOnly && !wordPrefixes)))
    }

    fun filter(ids: Set<java.util.UUID>?, zone: ZoneId = ZoneId.systemDefault()) = TranscriptSearchFilter(
        recordingIds = ids, phraseOnly = phraseOnly, speakerNumber = speaker.takeIf { it > 0 },
        unknownSpeakerOnly = speaker < 0, wordPrefixes = wordPrefixes, fuzzyEdits = fuzzyEdits, sort = sort,
        dateWindowMs = dateRange.windowMs(zone)
    )
}
data class ArchiveSearchPosition(val index:Int=0,val offset:Int=0){
    init{require(index>=0&&offset>=0)}
    fun clamped(count:Int):ArchiveSearchPosition{
        require(count>=0)
        return if(count==0)ArchiveSearchPosition()
            else if(index>=count)ArchiveSearchPosition(count-1,0)else this
    }
}
object ArchiveSearchNavigation{
    /** No timestamp-only matching and no first-match fallback for duplicate utterances. */
    fun exactIndex(hit:TranscriptHit,transcript:LocalTranscript,guard:()->Unit={}):Int?{
        guard()
        var found:Int?=null
        for((i,row) in transcript.segments.withIndex()){
            guard()
            if(row.startMs==hit.startMs&&row.endMs==hit.endMs&&row.text==hit.text&&row.speaker==hit.speaker){
                if(found!=null){guard();return null}
                found=i
            }
        }
        guard()
        return found
    }
}
