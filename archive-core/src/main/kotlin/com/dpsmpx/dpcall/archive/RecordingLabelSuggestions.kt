// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.util.Collections
import java.text.Normalizer
import java.util.Locale

/** Session-only evidence, never persisted as part of the manual label ledger. */
data class RecordingLabelTagSource(val tag:String,val source:NoteEvidence,val observedSegments:Int)
class RecordingLabelSuggestionReport(
    val draft:RecordingLabelDraft,val titleSource:NoteEvidence?,tagSources:List<RecordingLabelTagSource>,
    val scannedSegments:Int,val totalSegments:Int,val skippedLong:Int,val limited:Boolean
){
    val tagSources:List<RecordingLabelTagSource> = Collections.unmodifiableList(tagSources.toList())
    fun contains(source:NoteEvidence):Boolean=titleSource==source||tagSources.any{it.source==source}
}

/** Explicit, bounded, extractive candidates, never a factual summary or a persisted label. */
object RecordingLabelSuggestions {
    const val MAX_SEGMENTS = 2000
    const val MAX_CHARS = 200_000
    private const val MAX_TAGS = 6
    private val words = Regex("[\\p{L}\\p{M}]+")
    private val stop = setOf(
        "the","and","that","this","with","from","have","will","were","what","when","where","there","about",
        "your","you","they","their","then","just","also","would","could","should","hello","thanks","thank",
        "это","как","что","для","или","так","там","тут","вот","ещё","еще","уже","она","они","его","ему",
        "при","над","под","через","после","когда","где","если","тогда","чтобы","который","можно","будет",
        "были","быть","привет","спасибо","здравствуйте","хорошо","давайте","значит"
    )
    internal fun key(value:String) = Normalizer.normalize(value,Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    private fun eligible(value:String):Boolean {
        val normalized=key(value)
        return value.length in 3..32 && normalized !in stop &&
            RecordingLabels.validDraft("",listOf(value))
    }
    private data class Count(val original:String,val index:Int,var segments:Int)
    private data class Scan(val draft:RecordingLabelDraft?,val titleIndex:Int?,val tags:List<Count>,
        val scanned:Int,val skipped:Int,val limited:Boolean)

    private fun scan(segments:Sequence<String>,guard:()->Unit):Scan {
        var title=""
        var titleIndex:Int?=null
        var remaining=MAX_CHARS
        var scanned=0
        var skipped=0
        var limited=false
        val counts=linkedMapOf<String,Count>()
        for((index,text) in segments.withIndex()){
            guard()
            if(index>=MAX_SEGMENTS||text.length>remaining){limited=true;break}
            remaining-=text.length
            // A candidate must have a complete, bounded source quote.
            if(text.length>RussianConversationNotes.MAX_QUOTE_CHARS){skipped++;continue}
            scanned++
            val seen=hashSetOf<String>()
            val first=ArrayList<String>(8)
            for(match in words.findAll(text)){
                guard()
                val word=match.value
                if(!eligible(word))continue
                if(first.size<8)first.add(word)
                val normalized=key(word)
                if(seen.add(normalized)){
                    val previous=counts[normalized]
                    if(previous==null)counts[normalized]=Count(word,index,1) else previous.segments++
                }
            }
            if(title.isEmpty()&&first.size>=3){
                val candidate=first.joinToString(" ")
                if(RecordingLabels.validDraft(candidate,emptyList())){title=candidate;titleIndex=index}
            }
        }
        guard()
        val ranked=counts.values.filter{it.segments>=2}.sortedByDescending{it.segments}
        if(ranked.size>MAX_TAGS)limited=true
        val selected=ranked.take(MAX_TAGS)
        val tags=selected.map{it.original}
        guard()
        val draft = if (title.isBlank() && tags.isEmpty()) null else RecordingLabelDraft(title, tags)
        return Scan(draft,titleIndex,selected,scanned,skipped,limited)
    }
    fun suggest(segments:Sequence<String>,guard:()->Unit={}):RecordingLabelDraft?=scan(segments,guard).draft

    fun withEvidence(current:LocalTranscript,guard:()->Unit={}):RecordingLabelSuggestionReport? =
        scanWithCoverage(current,guard).suggestion

    /** Report skipped text even when the scan produced no usable tags or title. */
    internal data class Coverage(val suggestion: RecordingLabelSuggestionReport?, val scanned: Int, val limited: Boolean)
    internal fun scanWithCoverage(current: LocalTranscript, guard: () -> Unit): Coverage {
        guard()
        val rows=current.segments
        val result=scan(rows.asSequence().map{it.text},guard)
        val limited = result.limited || result.skipped > 0
        if (result.draft == null) return Coverage(null, result.scanned, limited)
        val cache=HashMap<Int,NoteEvidence>()
        fun source(index:Int):NoteEvidence=cache.getOrPut(index){
            guard()
            val row=rows[index]
            NoteEvidence(index,row.startMs,row.endMs,row.text,TaskSourceFingerprint.of(row))
        }
        val report=RecordingLabelSuggestionReport(result.draft,result.titleIndex?.let(::source),
            result.tags.map{guard();RecordingLabelTagSource(it.original,source(it.index),it.segments)},
            result.scanned,rows.size,result.skipped,result.limited)
        guard()
        return Coverage(report, result.scanned, limited)
    }
}
