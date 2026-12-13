// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.Collections

enum class ExplicitFactKind { AMOUNT, LENGTH, ADDRESS }
enum class ExplicitFactGateStatus { NOT_APPLICABLE, MARKERS_PRESENT, INSUFFICIENT_MARKERS, NO_SELECTION }

/** Conservative lexical veto for a few requested fact types. It detects explicit
 * value-shaped text, not factual correctness, semantic entailment, or whether
 * a value semantically refers to the requested entity. A narrow subject relation
 * check rejects some obvious mismatches but cannot certify attribution. No inferred values are returned. */
data class ExplicitFactGateResult(
    val status:ExplicitFactGateStatus,
    val required:Set<ExplicitFactKind>,
    val missing:Set<ExplicitFactKind>
)

data class GuardedEvidenceSelection(
    val status:EvidenceSelectionStatus,
    val gate:ExplicitFactGateResult,
    val sources:List<NumberedEvidence>
)

object ExplicitFactEvidence{
    private fun normal(text:String)=text.lowercase(Locale.ROOT).replace('ё','е')
    private fun words(pattern:String)=Regex("(?<![\\p{L}\\p{N}])(?:"+pattern+")(?![\\p{L}\\p{N}])")
    private val amountQuestion=words("сколько\\s+стоит|сколько\\s+(?:стоят|стоила|стоил|будет стоить)|какова\\s+стоимость|какая\\s+(?:цена|сумма)|каков\\s+размер\\s+платежа|how\\s+much|what\\s+(?:is|was)\\s+(?:the\\s+)?(?:total\\s+)?(?:price|cost|amount)")
    private val lengthQuestion=words("каков[ао]?\\s+(?:точная\\s+)?длин[ауы]|какая\\s+длина|сколько\\s+(?:метров|километров|сантиметров)|how\\s+long|what\\s+(?:is|was)\\s+(?:the\\s+)?(?:exact\\s+)?length")
    private val addressQuestion=words("какой\\s+(?:точный\\s+)?адрес|каков\\s+(?:точный\\s+)?адрес|по\\s+какому\\s+адресу|what\\s+(?:is|was)\\s+(?:the\\s+)?(?:exact\\s+)?(?:delivery\\s+)?address")
    private val number="\\d{1,12}(?:[ \\u00a0]\\d{3})*(?:[.,]\\d{1,6})?"
    private val amount=words(number+"\\s*(?:₽|руб(?:лей|ля|ль)?|доллар(?:ов|а)?|евро|usd|eur|rub|dollars?|euros?)|(?:₽|\\$|€)\\s*"+number)
    private val length=words(number+"\\s*(?:мм|см|м|км|миллиметр(?:ов|а)?|сантиметр(?:ов|а)?|метр(?:ов|а)?|километр(?:ов|а)?|mm|cm|m|km|meters?|metres?|kilometers?|kilometres?|feet|ft|miles?)")
    private val address=words("(?:улица|ул\\.|проспект|пр-т|переулок|бульвар|шоссе|набережная)\\s+[\\p{L}-]+(?:\\s+[\\p{L}-]+){0,3}\\s*,?\\s*(?:дом\\s+|д\\.\\s*)?\\d{1,6}[\\p{L}]?|\\d{1,6}\\s+[\\p{L}-]+(?:\\s+[\\p{L}-]+){0,3}\\s+(?:street|st\\.|road|rd\\.|avenue|ave\\.|lane|drive|boulevard)")
    // Intentionally conservative: reject a value-shaped quote if it is itself
    // tentative, questioned, hypothetical, explicitly missing or negated.
    private val uncertainty=words("не|нет|примерно|около|возможно|наверное|если|например|предположим|уточним|неизвестно|not|no|never|maybe|approximately|about|if|example|unknown|unconfirmed|estimate")
    fun requirements(question:String):Set<ExplicitFactKind>{
        require(question.length<=RussianQuestionRetriever.MAX_QUERY)
        val q=normal(question)
        val result=linkedSetOf<ExplicitFactKind>()
        if(amountQuestion.containsMatchIn(q))result.add(ExplicitFactKind.AMOUNT)
        if(lengthQuestion.containsMatchIn(q))result.add(ExplicitFactKind.LENGTH)
        if(addressQuestion.containsMatchIn(q))result.add(ExplicitFactKind.ADDRESS)
        return Collections.unmodifiableSet(result)
    }
    fun markers(quote:String):Set<ExplicitFactKind>{
        // Only bounded source quotes are eligible. No substring truncation.
        if(quote.length>RussianConversationNotes.MAX_QUOTE_CHARS||
            !TranscriptCorrections.validText(quote))return emptySet()
        val q=normal(quote)
        if(q.contains('?')||uncertainty.containsMatchIn(q))return emptySet()
        val result=linkedSetOf<ExplicitFactKind>()
        if(amount.containsMatchIn(q))result.add(ExplicitFactKind.AMOUNT)
        if(length.containsMatchIn(q))result.add(ExplicitFactKind.LENGTH)
        if(address.containsMatchIn(q))result.add(ExplicitFactKind.ADDRESS)
        return Collections.unmodifiableSet(result)
    }

    // Narrow, explicit subject phrases only. This is not a general entity recognizer.
    // Unknown grammar retains the earlier marker-only behavior and is never certified.
    private val targetWords=Regex("[\\p{L}]+(?:-[\\p{L}]+)?(?:\\s+[\\p{L}]+(?:-[\\p{L}]+)?){0,2}")
    private val unsupportedTargetWords=setOf("и","или","а","но","для","с","по","на","в","за","ли","and","or","but","for","with","in","on","of","the","a","an")
    private val russianToken=Regex("[а-я]+")
    private val nounSuffixes=listOf("ами","ями","ого","ему","ому","ыми","ими","ов","ев","ам","ям","ом","ем","ах","ях","ая","ый","ой","ую","а","я","у","ю","е","ы","и")
    private fun targetTokenPattern(token:String):String{
        val exact=Regex.escape(token)
        if(!russianToken.matches(token))return exact
        val suffix=nounSuffixes.firstOrNull{token.endsWith(it)&&token.length-it.length>=4}
        val stem=if(suffix==null)token else token.dropLast(suffix.length)
        if(stem.length<4)return exact
        return "(?:"+exact+"|"+Regex.escape(stem)+"(?:"+nounSuffixes.joinToString("|")+")?)"
    }
    internal fun targets(question:String):Map<ExplicitFactKind,String>{
        require(question.length<=RussianQuestionRetriever.MAX_QUERY)
        val q=normal(question).trim()
        val result=linkedMapOf<ExplicitFactKind,String>()
        for((kind,pattern) in listOf(ExplicitFactKind.AMOUNT to amountQuestion,ExplicitFactKind.LENGTH to lengthQuestion,ExplicitFactKind.ADDRESS to addressQuestion)){
            val match=pattern.find(q)?:continue
            if(match.range.first!=0)continue
            var tail=q.substring(match.range.last+1).trim().trimEnd('?','.','!').trim()
            // Restrict English extraction to a supported question form.
            if(match.value.startsWith("how much")){
                val direct=Regex("^does\\s+(?:(?:the|a|an)\\s+)?(.+)\\s+cost$").matchEntire(tail)?:continue
                tail=direct.groupValues[1]
            }else if(match.value.startsWith("how long")){
                continue
            }else if(match.value.startsWith("what ")){
                val of=Regex("^of\\s+(?:(?:the|a|an)\\s+)?(.+)$").matchEntire(tail)?:continue
                tail=of.groupValues[1]
            }
            if(!targetWords.matches(tail))continue
            val tokens=tail.split(Regex("\\s+"))
            if(tokens.any{it.length !in 3..48||it in unsupportedTargetWords})continue
            result[kind]=tokens.joinToString("\\s+",transform=::targetTokenPattern)
        }
        return Collections.unmodifiableMap(result)
    }

    private fun valuePattern(kind:ExplicitFactKind)=when(kind){
        ExplicitFactKind.AMOUNT->amount
        ExplicitFactKind.LENGTH->length
        ExplicitFactKind.ADDRESS->address
    }
    private fun relationPattern(kind:ExplicitFactKind,target:String):Regex{
        val label=when(kind){
            ExplicitFactKind.AMOUNT->"(?:цена|стоимость|сумма|price|cost|amount)"
            ExplicitFactKind.LENGTH->"(?:длина|length)"
            ExplicitFactKind.ADDRESS->"(?:адрес|address)"
        }
        val verb=when(kind){
            ExplicitFactKind.AMOUNT->"(?:стоит|стоят|стоил|стоила|costs?|costed)"
            ExplicitFactKind.LENGTH->"(?:имеет\\s+длину|длиной|is|measures?)"
            ExplicitFactKind.ADDRESS->"(?:находится\\s+по\\s+адресу|address\\s+is)"
        }
        val connector="(?:\\s+(?:составляет|составила|равна|равен|is|was))?"
        return Regex("(?:"+target+"\\s+"+verb+"|"+label+"\\s+(?:of\\s+(?:the\\s+)?)?"+target+connector+")")
    }
    private fun relationMatches(q:String,values:List<MatchResult>,relation:Regex):Boolean{
        if(values.size!=1)return false
        val prefix=q.substring(0,values.single().range.first)
            .split(Regex("[.!?;\\n\\r]")).last().trim()
            .trimEnd(':','—','–','-','=').trim()
        return relation.matches(prefix)
    }
    private fun targetMarkers(quote:String,targets:Map<ExplicitFactKind,String>,markers:Set<ExplicitFactKind>):Set<ExplicitFactKind>{
        val found=markers.toMutableSet()
        val q=normal(quote)
        for((kind,target) in targets){
            if(kind !in found)continue
            val values=valuePattern(kind).findAll(q).take(2).toList()
            if(!relationMatches(q,values,relationPattern(kind,target)))found.remove(kind)
        }
        return found
    }

    /** Per-query scorer for bounded retrieval. Compile one relation once, scan
     * only the requested value type. No model, persistent text or new index. */
    internal fun retrievalPriority(question:String):((String)->Int)?{
        val kind=requirements(question).singleOrNull()?:return null
        val target=targets(question)[kind]?:return null
        val pattern=valuePattern(kind)
        val relation=relationPattern(kind,target)
        return {quote->
            if(quote.length>RussianConversationNotes.MAX_QUOTE_CHARS||
                !TranscriptCorrections.validText(quote))1
            else{
                val q=normal(quote)
                if(q.contains('?')||uncertainty.containsMatchIn(q))1
                else{
                    val values=pattern.findAll(q).take(2).toList()
                    if(values.isEmpty())1
                    else if(relationMatches(q,values,relation))2 else 0
                }
            }
        }
    }

    /** Ranking only, not entailment or a filter. Unknown/compound questions retain
     * lexical retrieval order. A competing explicit value ranks after neutral text. */
    internal fun priority(quote:String,required:Set<ExplicitFactKind>,targets:Map<ExplicitFactKind,String>):Int{
        val kind=required.singleOrNull()?:return 1
        if(kind !in targets)return 1
        val raw=markers(quote)
        if(kind !in raw)return 1
        return if(kind in targetMarkers(quote,targets,raw))2 else 0
    }

    internal fun assess(required:Set<ExplicitFactKind>,selection:EvidenceSelectionResult,
                        guard:()->Unit={},
                        targets:Map<ExplicitFactKind,String> = emptyMap()):ExplicitFactGateResult{
        guard()
        if(selection.status!=EvidenceSelectionStatus.SELECTED)
            return ExplicitFactGateResult(ExplicitFactGateStatus.NO_SELECTION,required,emptySet())
        if(required.isEmpty())return ExplicitFactGateResult(ExplicitFactGateStatus.NOT_APPLICABLE,required,emptySet())
        val found=linkedSetOf<ExplicitFactKind>()
        val mismatched=linkedSetOf<ExplicitFactKind>()
        val distinctValues=mutableMapOf<ExplicitFactKind,MutableSet<String>>()
        for(source in selection.sources){
            guard()
            val quote=source.candidate.evidence.quote
            val raw=markers(quote)
            val bound=targetMarkers(quote,targets,raw)
            found.addAll(bound)
            for(kind in bound.intersect(targets.keys)){
                val pattern=when(kind){
                    ExplicitFactKind.AMOUNT->amount
                    ExplicitFactKind.LENGTH->length
                    ExplicitFactKind.ADDRESS->address
                }
                val value=pattern.find(normal(quote))?.value ?: continue
                distinctValues.getOrPut(kind){linkedSetOf()}.add(value)
            }
            // Do not retain a competing value from another selected quotation
            // merely because one selected quotation contains a matching value.
            mismatched.addAll((raw-bound).intersect(targets.keys))
        }
        // Different explicit values for one named subject are unresolved, not a vote.
        val conflicting=distinctValues.filterValues{it.size>1}.keys
        val missing=Collections.unmodifiableSet((required-found)+mismatched+conflicting)
        guard()
        return ExplicitFactGateResult(if(missing.isEmpty())ExplicitFactGateStatus.MARKERS_PRESENT
            else ExplicitFactGateStatus.INSUFFICIENT_MARKERS,required,missing)
    }

    /** Keep raw model status separate from this veto; never upgrade it to UNKNOWN
     * or certify a correct answer. Returned quotes are suppressed on a veto. */
    fun apply(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
              current:(java.util.UUID)->LocalTranscript?,guard:()->Unit={}):GuardedEvidenceSelection{
        val selection=LocalEvidenceSelection.resolve(request,answer,complete,current,guard)
        val gate=assess(request.requiredFacts,selection,guard,request.factTargets)
        guard()
        return GuardedEvidenceSelection(selection.status,gate,
            if(gate.status==ExplicitFactGateStatus.INSUFFICIENT_MARKERS)emptyList()else selection.sources)
    }
}
