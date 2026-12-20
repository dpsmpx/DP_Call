// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks

import com.dpsmpx.dpcall.archive.ExplicitOpenQuestions
import com.dpsmpx.dpcall.archive.LocalTranscript
import com.dpsmpx.dpcall.archive.TranscriptSegment
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException

/** Conservative Russian lexical baseline. Not a language model, speaker attribution,
 * intent certainty or automatic acceptance. Quotes and timestamps are evidence only. */
enum class SuggestionRule { EXPLICIT_PROMISE, EXPLICIT_AGREEMENT, ACTION_REQUEST, OPEN_QUESTION }
data class TaskSuggestion(val proposal:TaskProposal,val quote:String,val rule:SuggestionRule)
data class TaskSuggestionBatch(val items:List<TaskSuggestion>,val truncated:Boolean)

/** A proposal must be confirmed against the original recognized segment, even
 * after retranscription. SHA-256 binds exact source text, timing and speaker label. */
object TaskSourceFingerprint {
    fun of(segment:TranscriptSegment):String {
        val md=MessageDigest.getInstance("SHA-256")
        md.update(ByteBuffer.allocate(16).putLong(segment.startMs).putLong(segment.endMs).array())
        fun field(s:String?) {
            if(s==null) { md.update(ByteBuffer.allocate(4).putInt(-1).array());return }
            val bytes=s.toByteArray(Charsets.UTF_8)
            md.update(ByteBuffer.allocate(4).putInt(bytes.size).array());md.update(bytes)
        }
        field(segment.text);field(segment.speaker)
        return md.digest().joinToString(""){ "%02x".format(Locale.ROOT,it.toInt() and 255) }
    }
}

object RussianTaskSuggestions {
    const val MAX_RESULTS=100
    private fun normal(text:String)=text.lowercase(Locale.ROOT).replace('ё','е')
    private fun rx(pattern:String)=Regex("(?<![\\p{L}\\p{N}])(?:"+pattern+")(?![\\p{L}\\p{N}])")
    private val promise=rx("обещаю|обязуюсь|я обязуюсь|мы обязуемся|я пришлю|я отправлю|я сделаю|я проверю|я подготовлю|я перезвоню|я оплачу|мы отправим|мы подготовим")
    private val agreement=rx("договорились|согласовали|условились|решили что|решили сделать|подтверждаю договоренность")
    private val request=rx("пожалуйста отправь(?:те)?|пожалуйста пришли(?:те)?|пожалуйста проверь(?:те)?|нужно отправить|нужно подготовить|нужно проверить|необходимо оплатить|надо сделать|надо позвонить")
    // These are conservative exclusion cues, not a general negation parser.
    private val uncertain=rx("не обещаю|не обязуюсь|не договорились|не согласовали|не нужно|не надо|необходимо ли|возможно|наверное|может быть|если получится|в случае если|если|например|допустим|не смогу|не буду")
    private val actionTail=rx("отправить|отправлю|отправим|отправь|отправьте|прислать|пришлю|пришли|пришлите|сделать|сделаю|проверить|проверю|проверь|проверьте|подготовить|подготовлю|подготовим|перезвоню|позвонить|оплатить|оплачу|встретиться|обсудить|передать|закончить|сдать|купить|привезти|подписать|выполнить")
    private val token=Regex("[\\p{L}\\p{N}]+")
    /** Both the transcript scan and the notes dialog must identify the same proposal. */
    internal fun proposal(kind: CallTaskKind, evidence: TaskEvidence, fingerprint: String, quote: String): TaskProposal {
        val id=UUID.nameUUIDFromBytes(("dpcall-task-suggestion-v1:"+evidence.recordingId+":"+fingerprint).toByteArray(Charsets.UTF_8))
        val clipped=quote.trim().take(Task.MAX_TITLE)
        val title=if(clipped.lastOrNull()?.isHighSurrogate()==true)clipped.dropLast(1) else clipped
        return TaskProposal(id,kind,title.trimEnd(),evidence=evidence,sourceFingerprint=fingerprint)
    }

    internal fun isOpenQuestion(text: String): Boolean =
        text.length in 3..4096 && ExplicitOpenQuestions.matches(normal(text))

    fun scan(recordingId:UUID,transcript:LocalTranscript,existing:Set<TaskEvidence> = emptySet(),
             cancelled:()->Boolean={false},limit:Int=MAX_RESULTS):TaskSuggestionBatch {
        require(limit in 1..MAX_RESULTS)
        val out=ArrayList<TaskSuggestion>()
        val seen=HashSet<TaskEvidence>()
        val seenText=HashSet<String>()
        for(segment in transcript.segments) {
            if(cancelled()) throw CancellationException("Task suggestion scan cancelled")
            if(segment.text.length !in 3..4096) continue
            val quote=segment.text.trim()
            val text=normal(quote)
            val rule=when {
                ExplicitOpenQuestions.matches(text) -> SuggestionRule.OPEN_QUESTION
                text.contains('?') || uncertain.containsMatchIn(text) -> continue
                promise.containsMatchIn(text) -> SuggestionRule.EXPLICIT_PROMISE
                agreement.containsMatchIn(text) -> SuggestionRule.EXPLICIT_AGREEMENT
                request.containsMatchIn(text) -> SuggestionRule.ACTION_REQUEST
                else -> continue
            }
            if(rule!=SuggestionRule.OPEN_QUESTION &&
                (!actionTail.containsMatchIn(text)||token.findAll(text).take(4).count()<3)) continue
            val evidence=TaskEvidence(recordingId,segment.startMs,segment.endMs)
            if(evidence in existing || !seen.add(evidence)) continue
            val normalized=token.findAll(text).joinToString(" "){it.value}
            if(!seenText.add(normalized)) continue
            if(out.size==limit) return TaskSuggestionBatch(out,true)
            val fingerprint=TaskSourceFingerprint.of(segment)
            val kind=when(rule) {
                SuggestionRule.EXPLICIT_PROMISE -> CallTaskKind.PROMISE
                SuggestionRule.EXPLICIT_AGREEMENT -> CallTaskKind.AGREEMENT
                SuggestionRule.ACTION_REQUEST -> CallTaskKind.TASK
                SuggestionRule.OPEN_QUESTION -> CallTaskKind.OPEN_QUESTION
            }
            out.add(TaskSuggestion(proposal(kind,evidence,fingerprint,quote),segment.text,rule))
        }
        return TaskSuggestionBatch(out,false)
    }
}
