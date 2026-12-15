// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.util.UUID
import java.util.PriorityQueue
import java.util.concurrent.CancellationException

data class RelatedEvidence(val term:String,val source:NoteEvidence,val candidate:NoteEvidence)
data class RelatedConversation(val recordingId:UUID,val displayName:String,val sharedTerms:Int,val sourceTerms:Int,
    val evidence:List<RelatedEvidence>)
data class RelatedConversationReport(val sourceId:UUID,val matches:List<RelatedConversation>,val sourceTerms:Int,
    val eligibleRecords:Int,val visitedRecords:Int,val searchedRecords:Int,val missingTranscripts:Int,
    val transcriptFailures:Int,val metadataFailures:Int,val scannedSegments:Long,val skippedLong:Long,val limited:Boolean)

/** Exact normalized lexical overlap only; no inferred identity or semantic equivalence.
 * Read one candidate transcript at a time; retain a bounded set of source terms and
 * the top ranked candidates with exact quotes from both recordings. */
object RelatedConversationSearch{
    const val MAX_TERMS=24
    const val MAX_VOCABULARY=2048
    const val MAX_RESULTS=10
    const val MAX_PAIRS=4
    const val MIN_SHARED_TERMS=2
    private val extraStops=setOf("привет","спасибо","хорошо","ладно","понятно","давайте","значит","просто","только",
        "очень","сейчас","потом","вообще","который","которая","которые","чтобы","потому","можно","нужно","надо",
        "сегодня","завтра","вчера","тогда","здесь","такой","такая","такое","такие","наверное","конечно","возможно")
    private fun terms(text:String)=RussianQuestionRetriever.contentTerms(text).filter{it !in extraStops}.toSet()
    private data class Term(var count:Int,val index:Int)
    private data class Scan(val terms:Map<String,Term>,val scanned:Int,val skipped:Int,val chars:Int,val limited:Boolean)
    private fun scan(value:LocalTranscript,budget:Int,allowed:Set<String>?,guard:()->Unit):Scan{
        val result=HashMap<String,Term>()
        var scanned=0;var skipped=0;var chars=0;var limited=false
        for((index,row) in value.segments.withIndex()){
            guard()
            if(row.text.length>RussianConversationNotes.MAX_QUOTE_CHARS){skipped++;continue}
            if(row.text.length>budget-chars){limited=true;break}
            chars+=row.text.length;scanned++
            for(word in terms(row.text)){
                if(allowed!=null&&word !in allowed)continue
                val old=result[word]
                if(old!=null)old.count++
                else if(result.size<MAX_VOCABULARY)result[word]=Term(1,index)
                else limited=true
            }
        }
        guard()
        return Scan(result,scanned,skipped,chars,limited)
    }
    private fun evidence(value:LocalTranscript,index:Int):NoteEvidence{
        val row=value.segments[index]
        return NoteEvidence(index,row.startMs,row.endMs,row.text,TaskSourceFingerprint.of(row))
    }
    /** Compare two explicitly selected transcripts, independent of related-search ranking. */
    fun compare(first:ArchiveRecording,second:ArchiveRecording,a:LocalTranscript,b:LocalTranscript,
        guard:()->Unit={}):ConversationComparison{
        require(first.id!=second.id)
        val left=scan(a,RussianConversationNotes.MAX_SCAN_CHARS,null,guard)
        val right=scan(b,RussianConversationNotes.MAX_SCAN_CHARS,null,guard)
        val shared=left.terms.keys.intersect(right.terms.keys)
        val leftOnly=left.terms.keys-right.terms.keys
        val rightOnly=right.terms.keys-left.terms.keys
        fun quote(value:LocalTranscript,term:Term):NoteEvidence{
            guard()
            return evidence(value,term.index).also{require(QuestionEvidence.matches(value,it))}
        }
        val common=shared.sortedWith(compareByDescending<String>{
            minOf(left.terms.getValue(it).count,right.terms.getValue(it).count)
        }.thenBy{it}).take(ConversationComparison.MAX_TERMS).map{word->
            ComparisonTerm(word,quote(a,left.terms.getValue(word)),quote(b,right.terms.getValue(word)))
        }
        fun exclusive(words:Set<String>,scan:Scan,value:LocalTranscript,isLeft:Boolean)=
            words.sortedWith(compareByDescending<String>{scan.terms.getValue(it).count}.thenBy{it})
                .take(ConversationComparison.MAX_TERMS).map{word->
                    val q=quote(value,scan.terms.getValue(word))
                    ComparisonTerm(word,q.takeIf{isLeft},q.takeUnless{isLeft})
                }
        val terms=common+exclusive(leftOnly,left,a,true)+exclusive(rightOnly,right,b,false)
        val limited=left.limited||right.limited||left.skipped>0||right.skipped>0||
            listOf(shared.size,leftOnly.size,rightOnly.size).any{it>ConversationComparison.MAX_TERMS}
        guard()
        return ConversationComparison(first,second,terms,shared.size,leftOnly.size,rightOnly.size,
            left.scanned,a.segments.size,right.scanned,b.segments.size,left.skipped,right.skipped,limited)
    }
    private val order=compareByDescending<RelatedConversation>{it.sharedTerms}.thenBy{it.recordingId}
    fun search(sourceId:UUID,source:LocalTranscript,records:List<ArchiveRecording>,metadataFailures:Int,
        fileQuery:String="",read:(UUID)->LocalTranscript?,guard:()->Unit={}):RelatedConversationReport{
        guard()
        require(fileQuery.length<=ArchiveQuestionSearch.MAX_FILE_QUERY&&metadataFailures>=0)
        val eligible=ArchiveCatalog.filter(records.filter{it.id!=sourceId},fileQuery)
            .sortedWith(compareByDescending<ArchiveRecording>{it.importedAtMs}.thenBy{it.id})
        val seed=scan(source,RussianConversationNotes.MAX_SCAN_CHARS,null,guard)
        val selected=seed.terms.entries.sortedWith(compareByDescending<Map.Entry<String,Term>>{it.value.count}
            .thenBy{it.key}).take(MAX_TERMS)
        val sourceEvidence=selected.associate{guard();it.key to evidence(source,it.value.index)}
        var limited=seed.limited||seed.terms.size>MAX_TERMS
        var scanned=seed.scanned.toLong();var skipped=seed.skipped.toLong();var chars=seed.chars
        var visited=0;var searched=0;var missing=0;var failures=0
        val best=PriorityQueue(order.reversed())
        if(sourceEvidence.size>=MIN_SHARED_TERMS){
            for(record in eligible){
                guard()
                if(visited>=ArchiveQuestionSearch.MAX_RECORDS||chars>=ArchiveQuestionSearch.MAX_SCAN_CHARS){
                    limited=true;break
                }
                visited++
                val current=try{read(record.id)}
                catch(e:CancellationException){throw e}
                catch(e:SecurityException){throw e}
                catch(_:Exception){guard();failures++;continue}
                guard()
                if(current==null){missing++;continue}
                searched++
                val remaining=ArchiveQuestionSearch.MAX_SCAN_CHARS-chars
                val scan=scan(current,minOf(remaining,RussianConversationNotes.MAX_SCAN_CHARS),sourceEvidence.keys,guard)
                // Do not open more records after the global budget cannot fit the next row.
                // A per-transcript cap alone must not terminate the archive scan.
                val globalExhausted=scan.limited&&remaining<=RussianConversationNotes.MAX_SCAN_CHARS
                chars+=scan.chars;scanned+=scan.scanned;skipped+=scan.skipped
                limited=limited||scan.limited
                if(scan.terms.size<MIN_SHARED_TERMS){if(globalExhausted)break;continue}
                val pairs=selected.asSequence().map{it.key}.filter{it in scan.terms}.take(MAX_PAIRS).map{word->
                    guard()
                    val first=sourceEvidence.getValue(word)
                    val second=evidence(current,scan.terms.getValue(word).index)
                    require(QuestionEvidence.matches(source,first)&&QuestionEvidence.matches(current,second))
                    RelatedEvidence(word,first,second)
                }.toList()
                val candidate=RelatedConversation(record.id,record.displayName,scan.terms.size,sourceEvidence.size,pairs)
                if(best.size<MAX_RESULTS)best.add(candidate)
                else{
                    limited=true
                    if(order.compare(candidate,best.peek())<0){best.poll();best.add(candidate)}
                }
                if(globalExhausted)break
            }
        }
        guard()
        return RelatedConversationReport(sourceId,best.sortedWith(order),sourceEvidence.size,eligible.size,visited,searched,
            missing,failures,metadataFailures,scanned,skipped,limited)
    }
}
