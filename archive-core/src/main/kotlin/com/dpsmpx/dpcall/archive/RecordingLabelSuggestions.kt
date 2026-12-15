// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.text.Normalizer
import java.util.Locale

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
    private fun key(value:String) = Normalizer.normalize(value,Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    private fun eligible(value:String):Boolean {
        val normalized=key(value)
        return value.length in 3..32 && normalized !in stop &&
            RecordingLabels.validDraft("",listOf(value))
    }
    private data class Count(val original:String,var segments:Int)
    fun suggest(segments:Sequence<String>,guard:()->Unit={}):RecordingLabelDraft? {
        var title=""
        var remaining=MAX_CHARS
        val counts=linkedMapOf<String,Count>()
        for(text in segments.take(MAX_SEGMENTS)){
            guard()
            if(text.length>remaining)break
            remaining-=text.length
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
                    if(previous==null)counts[normalized]=Count(word,1) else previous.segments++
                }
            }
            if(title.isEmpty()&&first.size>=3){
                val candidate=first.joinToString(" ")
                if(RecordingLabels.validDraft(candidate,emptyList()))title=candidate
            }
        }
        guard()
        val tags=counts.values.filter{it.segments>=2}
            .sortedByDescending{it.segments}.take(MAX_TAGS).map{it.original}
        guard()
        return if(title.isBlank()&&tags.isEmpty())null else RecordingLabelDraft(title,tags)
    }
}
