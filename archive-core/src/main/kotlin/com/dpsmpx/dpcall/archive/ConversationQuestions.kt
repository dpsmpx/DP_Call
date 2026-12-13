// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.util.Locale
import java.util.UUID
import java.util.PriorityQueue

data class QuestionMatch(val evidence:NoteEvidence,val matchedTerms:Int,val exactTerms:Int,val totalTerms:Int,val phrase:Boolean=false,val factPriority:Int=1)
data class QuestionReport(val recordingId:UUID,val matches:List<QuestionMatch>,val totalSegments:Int,
    val scannedSegments:Int,val skippedLong:Int,val limited:Boolean,val usableQuery:Boolean,val scannedChars:Int=0,val scanTruncated:Boolean=false)

/** A local evidence retrieval boundary, not a generative model or remote client.
 * Consumers may display only verified source quotations, not generated answers. */
fun interface LocalQuestionRetriever{
    fun retrieve(id:UUID,transcript:LocalTranscript,question:String,guard:()->Unit):QuestionReport
}

object QuestionEvidence{
    fun matches(transcript:LocalTranscript,evidence:NoteEvidence):Boolean{
        val row=transcript.segments.getOrNull(evidence.index)?:return false
        return row.startMs==evidence.startMs&&row.endMs==evidence.endMs&&row.text==evidence.quote&&
            TaskSourceFingerprint.of(row)==evidence.fingerprint
    }
}

/** Bounded lexical ranking. Inflection matching is a deliberately conservative
 * suffix heuristic, not a Russian morphological analyzer or semantic search. */
object RussianQuestionRetriever:LocalQuestionRetriever{
    const val MAX_QUERY=512
    const val MAX_TERMS=24
    const val MAX_RESULTS=12
    private val words=Regex("[\\p{L}\\p{N}]+")
    private val russian=Regex("[а-я]+")
    private val stops=setOf("что","кто","как","где","когда","куда","откуда","почему","зачем","какой","какая","какие","какое","сколько","который","которые","ли","это","вот","был","была","были","будет","быть","есть","уже","про","об","о","по","на","из","за","для","при","с","со","в","во","у","и","а","но","или","же","бы","мне","нам","вы","мы","он","она","они","я","ты","пожалуйста","расскажи","скажи")
    private val suffixes=listOf("иями","ями","ами","ого","ему","ому","ыми","ими","иях","иях","иям","ах","ях","ов","ев","ей","ам","ям","ом","ем","ую","юю","ая","яя","ое","ее","ые","ие","ый","ий","ой","а","я","ы","и","у","ю","е","о")
    private fun normalize(text:String)=text.lowercase(Locale.ROOT).replace('ё','е')
    private fun tokens(text:String):Sequence<String> = words.findAll(normalize(text)).map{it.value}
    private fun root(token:String):String{
        if(!russian.matches(token))return token
        val suffix=suffixes.firstOrNull{token.endsWith(it)&&token.length-it.length>=5}?:return token
        return token.dropLast(suffix.length)
    }
    private data class Ranked(val index:Int,val matched:Int,val exact:Int,val phrase:Boolean,val factPriority:Int)
    private val order=compareByDescending<Ranked>{it.factPriority}.thenByDescending{it.matched}.thenByDescending{it.exact}
        .thenByDescending{it.phrase}.thenBy{it.index}

    internal fun contentTerms(text:String):Sequence<String> = tokens(text).filter{it.length in 4..64&&it !in stops&&it.any{ch->ch.isLetter()}}

    internal fun queryTerms(question:String):List<String>{
        require(question.length<=MAX_QUERY){"Question too long"}
        return tokens(question).filter{it !in stops&&it.length<=64}.distinct().take(MAX_TERMS+1).toList()
    }

    override fun retrieve(id:UUID,transcript:LocalTranscript,question:String,guard:()->Unit):QuestionReport=
        retrieveBounded(id,transcript,queryTerms(question),RussianConversationNotes.MAX_SCAN_CHARS,guard,
            ExplicitFactEvidence.retrievalPriority(question))

    internal fun retrieveBounded(id:UUID,transcript:LocalTranscript,query:List<String>,budget:Int,guard:()->Unit):QuestionReport=
        retrieveBounded(id,transcript,query,budget,guard,null)

    internal fun retrieveBounded(id:UUID,transcript:LocalTranscript,query:List<String>,budget:Int,guard:()->Unit,
        priority:((String)->Int)?):QuestionReport{
        guard()
        require(budget in 0..RussianConversationNotes.MAX_SCAN_CHARS)
        val rows=transcript.segments
        if(query.isEmpty()||query.size>MAX_TERMS)return QuestionReport(id,emptyList(),rows.size,0,0,false,false)
        val roots=query.map(::root)
        val best=PriorityQueue(order.reversed())
        var scanned=0;var skipped=0;var chars=0;var matches=0;var limited=false
        for((index,row) in rows.withIndex()){
            guard()
            if(row.text.length>RussianConversationNotes.MAX_QUOTE_CHARS){skipped++;continue}
            if(row.text.length>budget-chars){limited=true;break}
            chars+=row.text.length;scanned++
            val terms=tokens(row.text).filter{it.length<=64}.toList()
            val exact=terms.toHashSet()
            val forms=terms.mapTo(HashSet(),::root)
            var found=0;var literal=0
            for(i in query.indices){
                if(query[i] in exact){found++;literal++}
                else if(roots[i].length>=5&&roots[i] in forms)found++
            }
            val factPriority=priority?.invoke(row.text)?:1
            // Explicit subject/value matches may bridge a short Russian noun's
            // inflection that the generic lexical stemmer deliberately ignores.
            if(found==0&&factPriority!=2)continue
            val phrase=query.size>1&&terms.size>=query.size&&(0..terms.size-query.size).any{start->query.indices.all{terms[start+it]==query[it]}}
            val candidate=Ranked(index,found,literal,phrase,factPriority)
            matches++
            if(best.size<MAX_RESULTS)best.add(candidate)
            else if(order.compare(candidate,best.peek())<0){best.poll();best.add(candidate)}
        }
        val result=best.sortedWith(order).map{ranked->
            guard()
            val row=rows[ranked.index]
            QuestionMatch(NoteEvidence(ranked.index,row.startMs,row.endMs,row.text,TaskSourceFingerprint.of(row)),ranked.matched,ranked.exact,query.size,ranked.phrase,ranked.factPriority)
        }
        guard()
        return QuestionReport(id,result,rows.size,scanned,skipped,limited||matches>MAX_RESULTS,true,chars,limited)
    }
}
