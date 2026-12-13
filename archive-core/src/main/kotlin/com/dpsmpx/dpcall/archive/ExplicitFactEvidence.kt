// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.Collections

enum class ExplicitFactKind { AMOUNT, LENGTH, ADDRESS }
enum class ExplicitFactGateStatus { NOT_APPLICABLE, MARKERS_PRESENT, INSUFFICIENT_MARKERS, NO_SELECTION }

/** Conservative lexical veto for a few requested fact types. It detects explicit
 * value-shaped text, not factual correctness, semantic entailment, or whether
 * a value refers to the requested entity. No inferred values are returned. */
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
    internal fun assess(required:Set<ExplicitFactKind>,selection:EvidenceSelectionResult,
                        guard:()->Unit={}):ExplicitFactGateResult{
        guard()
        if(selection.status!=EvidenceSelectionStatus.SELECTED)
            return ExplicitFactGateResult(ExplicitFactGateStatus.NO_SELECTION,required,emptySet())
        if(required.isEmpty())return ExplicitFactGateResult(ExplicitFactGateStatus.NOT_APPLICABLE,required,emptySet())
        val found=linkedSetOf<ExplicitFactKind>()
        for(source in selection.sources){
            guard()
            found.addAll(markers(source.candidate.evidence.quote))
        }
        val missing=Collections.unmodifiableSet(required-found)
        guard()
        return ExplicitFactGateResult(if(missing.isEmpty())ExplicitFactGateStatus.MARKERS_PRESENT
            else ExplicitFactGateStatus.INSUFFICIENT_MARKERS,required,missing)
    }

    /** Keep raw model status separate from this veto; never upgrade it to UNKNOWN
     * or certify a correct answer. Returned quotes are suppressed on a veto. */
    fun apply(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
              current:(java.util.UUID)->LocalTranscript?,guard:()->Unit={}):GuardedEvidenceSelection{
        val selection=LocalEvidenceSelection.resolve(request,answer,complete,current,guard)
        val gate=assess(request.requiredFacts,selection,guard)
        guard()
        return GuardedEvidenceSelection(selection.status,gate,
            if(gate.status==ExplicitFactGateStatus.INSUFFICIENT_MARKERS)emptyList()else selection.sources)
    }
}
