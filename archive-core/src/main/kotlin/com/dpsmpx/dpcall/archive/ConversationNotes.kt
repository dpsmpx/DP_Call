// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.util.Locale
import java.util.UUID

enum class NoteKind { SUMMARY, DECISION, PROMISE, REQUEST, QUESTION, DATE, AMOUNT, ADDRESS, KEYWORD, PERSON, ORGANIZATION, DETAIL, OPEN_QUESTION }
data class NoteEvidence(val index:Int,val startMs:Long,val endMs:Long,val quote:String,val fingerprint:String)
data class ConversationNote(val kind:NoteKind,val evidence:NoteEvidence,val keyword:String?=null)
data class ConversationNotes(val recordingId:UUID,val notes:List<ConversationNote>,val totalSegments:Int,
    val scannedSegments:Int,val skippedLong:Int,val limited:Boolean)

/** Extractive Russian baseline. All results are candidates, not verified facts.
 * No generated statements, external inference, task creation or disk cache. */
object RussianConversationNotes{
    const val MAX_QUOTE_CHARS=4096
    const val MAX_SCAN_CHARS=2_000_000
    const val MAX_PER_KIND=12
    private const val SUMMARY_SLOTS=6
    const val DETAIL_SLOTS=24
    private const val MAX_VOCABULARY=2048
    private const val MAX_KEYWORDS=8
    private fun normal(text:String)=text.lowercase(Locale.ROOT).replace('ё','е')
    private fun rx(pattern:String)=Regex("(?<![\\p{L}\\p{N}])(?:"+pattern+")(?![\\p{L}\\p{N}])")
    private val decision=rx("договорились|согласовали|условились|решили|утвердили|приняли решение")
    private val promise=rx("обещаю|обязуюсь|обязуемся|я пришлю|я отправлю|я сделаю|я проверю|я подготовлю|я перезвоню|я оплачу|мы отправим|мы подготовим")
    private val request=rx("пожалуйста|нужно|необходимо|надо")
    private val uncertainty=rx("не договорились|не согласовали|не решили|не утвердили|не обещаю|не обязуюсь|не нужно|не надо|необходимо ли|возможно|наверное|может быть|если|например|допустим|не смогу|не буду")
    private val date=rx("\\d{1,2}[./-]\\d{1,2}(?:[./-]\\d{2,4})?|\\d{1,2}:\\d{2}|\\d{1,2}\\s+(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря)|сегодня|завтра|послезавтра|вчера|в понедельник|во вторник|в среду|в четверг|в пятницу|в субботу|в воскресенье")
    private val amount=rx("\\d[\\d \\u00a0]*(?:[.,]\\d+)?\\s*(?:₽|руб(?:лей|ля|ль)?\\.?|копеек|доллар(?:ов|а)?|евро)|(?:₽|\\$|€)\\s*\\d+(?:[.,]\\d+)?")
    private val address=rx("(?:улица|ул\\.|проспект|переулок|бульвар|шоссе|набережная)\\s+[\\p{L}\\p{N}-]+(?:\\s+[\\p{L}\\p{N}-]+){0,3}")
    private val token=Regex("[а-я]{4,30}")
    private val stops=setOf("который","которая","которые","которое","чтобы","потому","просто","только","очень","сейчас","тогда","здесь","потом","такой","такая","такие","такое","вообще","можно","будет","бывает","этого","этому","этими","этого","этот","этим","эта","этих","себя","себе","тебя","тебе","меня","мне","нашего","нашей","наших","вашего","вашей","ваших","нашем","вашем","есть","были","было","была","будем","давайте","значит","хорошо","ладно","понятно","привет","спасибо","сегодня","завтра","вчера","нужно","надо","может","если","например","пожалуйста")
    private data class Pick(val index:Int,val score:Int)
    private data class Term(var count:Int,val index:Int)

    fun analyze(id:UUID,transcript:LocalTranscript,guard:()->Unit={}):ConversationNotes{
        guard()
        val rows=transcript.segments
        val buckets=arrayOfNulls<Pick>(SUMMARY_SLOTS)
        val detailBuckets=arrayOfNulls<Pick>(DETAIL_SLOTS)
        val categories=linkedMapOf<NoteKind,MutableList<Int>>()
        val seen=hashMapOf<NoteKind,MutableSet<String>>()
        val terms=HashMap<String,Term>()
        val mentions=LinkedHashMap<Pair<NoteKind,String>,Pair<Int,String>>()
        var scanned=0;var skipped=0;var chars=0;var limited=false
        for((index,row) in rows.withIndex()){
            guard()
            if(row.text.length>MAX_QUOTE_CHARS){skipped++;continue}
            if(row.text.length>MAX_SCAN_CHARS-chars){limited=true;break}
            chars+=row.text.length;scanned++
            val normalized=normal(row.text)
            val found=ArrayList<NoteKind>(7)
            if(ExplicitOpenQuestions.matches(normalized))found.add(NoteKind.OPEN_QUESTION)
            else if(!uncertainty.containsMatchIn(normalized)&&!normalized.contains('?')){
                if(decision.containsMatchIn(normalized))found.add(NoteKind.DECISION)
                if(promise.containsMatchIn(normalized))found.add(NoteKind.PROMISE)
                if(request.containsMatchIn(normalized))found.add(NoteKind.REQUEST)
            }
            if(normalized.contains('?'))found.add(NoteKind.QUESTION)
            if(date.containsMatchIn(normalized))found.add(NoteKind.DATE)
            if(amount.containsMatchIn(normalized))found.add(NoteKind.AMOUNT)
            if(address.containsMatchIn(normalized))found.add(NoteKind.ADDRESS)
            for(kind in found){
                val matches=categories.getOrPut(kind){ArrayList()}
                val duplicates=seen.getOrPut(kind){HashSet()}
                if(normalized !in duplicates){
                    if(matches.size==MAX_PER_KIND)limited=true
                    else{matches.add(index);duplicates.add(normalized)}
                }
            }
            for(mention in ExplicitEntityMentions.find(row.text,guard)){
                val key=mention.kind to normal(mention.literal)
                if(key !in mentions){
                    if(mentions.keys.count{it.first==mention.kind}>=MAX_PER_KIND)limited=true
                    else mentions[key]=index to mention.literal
                }
            }
            val words=token.findAll(normalized).map{it.value}.filter{it !in stops}.toSet()
            for(word in words){
                val previous=terms[word]
                if(previous!=null)previous.count++
                else if(terms.size<MAX_VOCABULARY)terms[word]=Term(1,index)
                else limited=true
            }
            // The detailed outline samples more of the timeline than the compact summary.
            // Keep the entire source quote (including uncertainty); never synthesize facts.
            if(words.isNotEmpty()||found.isNotEmpty()){
                val slot=(index.toLong()*DETAIL_SLOTS/rows.size).toInt().coerceAtMost(DETAIL_SLOTS-1)
                val score=words.size.coerceAtMost(20)+found.size*12
                if(score>(detailBuckets[slot]?.score?:-1))detailBuckets[slot]=Pick(index,score)
            }
            if(words.size>=2||found.isNotEmpty()){
                val slot=(index.toLong()*SUMMARY_SLOTS/rows.size).toInt().coerceAtMost(SUMMARY_SLOTS-1)
                val score=words.size.coerceAtMost(20)+found.size*12
                if(score>(buckets[slot]?.score?:-1))buckets[slot]=Pick(index,score)
            }
        }
        val cache=HashMap<Int,NoteEvidence>()
        fun evidence(index:Int):NoteEvidence=cache.getOrPut(index){
            guard()
            val row=rows[index]
            NoteEvidence(index,row.startMs,row.endMs,row.text,TaskSourceFingerprint.of(row))
        }
        val result=ArrayList<ConversationNote>()
        val summarySeen=HashSet<String>()
        for(pick in buckets.filterNotNull()){
            if(summarySeen.add(normal(rows[pick.index].text)))result.add(ConversationNote(NoteKind.SUMMARY,evidence(pick.index)))
        }
        val detailSeen=HashSet<String>()
        for(pick in detailBuckets.filterNotNull()){
            guard()
            if(detailSeen.add(normal(rows[pick.index].text)))
                result.add(ConversationNote(NoteKind.DETAIL,evidence(pick.index)))
        }
        for(kind in NoteKind.entries){
            for(index in categories[kind].orEmpty())result.add(ConversationNote(kind,evidence(index)))
        }
        for((key,source) in mentions){
            guard()
            result.add(ConversationNote(key.first,evidence(source.first),source.second))
        }
        val keywords=terms.entries.filter{it.value.count>=2}
            .sortedWith(compareByDescending<Map.Entry<String,Term>>{it.value.count}.thenBy{it.key})
        if(keywords.size>MAX_KEYWORDS)limited=true
        for((word,term) in keywords.take(MAX_KEYWORDS))result.add(ConversationNote(NoteKind.KEYWORD,evidence(term.index),word))
        guard()
        return ConversationNotes(id,result,rows.size,scanned,skipped,limited)
    }
}
