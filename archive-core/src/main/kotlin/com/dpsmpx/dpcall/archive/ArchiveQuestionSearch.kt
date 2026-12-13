// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.PriorityQueue
import java.util.concurrent.CancellationException

data class ArchiveQuestionMatch(val recordingId:UUID,val displayName:String,val match:QuestionMatch)
data class ArchiveQuestionReport(val matches:List<ArchiveQuestionMatch>,val eligibleRecords:Int,
    val visitedRecords:Int,val searchedRecords:Int,val missingTranscripts:Int,val transcriptFailures:Int,
    val metadataFailures:Int,val scannedSegments:Long,val skippedLong:Long,val limited:Boolean,val usableQuery:Boolean)

/** One transcript at a time; no persistent index or accumulation of full plaintext.
 * Recent imports first, deterministic UUID tie-break. Narrow by filename for older
 * records; the report explicitly describes the bounded coverage. */
object ArchiveQuestionSearch{
    const val MAX_RECORDS=256
    const val MAX_SCAN_CHARS=8_000_000
    const val MAX_FILE_QUERY=256
    private val order=compareByDescending<ArchiveQuestionMatch>{it.match.factPriority}
        .thenByDescending{it.match.matchedTerms}
        .thenByDescending{it.match.exactTerms}.thenByDescending{it.match.phrase}
        .thenBy{it.recordingId}.thenBy{it.match.evidence.index}

    fun search(records:List<ArchiveRecording>,metadataFailures:Int,question:String,fileQuery:String="",
        read:(UUID)->LocalTranscript?,guard:()->Unit={}):ArchiveQuestionReport{
        guard()
        require(fileQuery.length<=MAX_FILE_QUERY&&metadataFailures>=0)
        val query=RussianQuestionRetriever.queryTerms(question)
        val priority=ExplicitFactEvidence.retrievalPriority(question)
        val eligible=ArchiveCatalog.filter(records,fileQuery)
            .sortedWith(compareByDescending<ArchiveRecording>{it.importedAtMs}.thenBy{it.id})
        val usable=query.isNotEmpty()&&query.size<=RussianQuestionRetriever.MAX_TERMS
        if(!usable)return ArchiveQuestionReport(emptyList(),eligible.size,0,0,0,0,metadataFailures,0,0,false,false)
        val best=PriorityQueue(order.reversed())
        var visited=0;var searched=0;var missing=0;var failures=0
        var scanned=0L;var skipped=0L;var chars=0;var limited=false
        for(record in eligible){
            guard()
            if(visited>=MAX_RECORDS||chars>=MAX_SCAN_CHARS){limited=true;break}
            visited++
            val current=try{read(record.id)}
            catch(e:CancellationException){throw e}
            catch(e:SecurityException){throw e}
            catch(_:Exception){guard();failures++;continue}
            guard()
            if(current==null){missing++;continue}
            searched++
            val remaining=MAX_SCAN_CHARS-chars
            val report=RussianQuestionRetriever.retrieveBounded(record.id,current,query,
                minOf(remaining,RussianConversationNotes.MAX_SCAN_CHARS),guard,priority)
            chars+=report.scannedChars;scanned+=report.scannedSegments;skipped+=report.skippedLong
            limited=limited||report.limited
            for(match in report.matches){
                guard()
                require(QuestionEvidence.matches(current,match.evidence)){"Invalid quotation"}
                val candidate=ArchiveQuestionMatch(record.id,record.displayName,match)
                if(best.size<RussianQuestionRetriever.MAX_RESULTS)best.add(candidate)
                else{
                    limited=true
                    if(order.compare(candidate,best.peek())<0){best.poll();best.add(candidate)}
                }
            }
            // Top-K truncation is not a scan-budget failure. Stop only when the
            // global remaining character budget cannot fit the next utterance.
            if(report.scanTruncated&&remaining<=RussianConversationNotes.MAX_SCAN_CHARS)break
        }
        guard()
        return ArchiveQuestionReport(best.sortedWith(order),eligible.size,visited,searched,missing,failures,
            metadataFailures,scanned,skipped,limited,true)
    }
}
