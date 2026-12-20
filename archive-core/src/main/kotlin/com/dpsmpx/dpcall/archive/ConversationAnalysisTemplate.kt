// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Collections

/** Selection only: no prompts, inferred facts, persistent plaintext or executable instructions. */
class ConversationAnalysisTemplate(kinds:Set<NoteKind>){
    val kinds:Set<NoteKind> = Collections.unmodifiableSet(kinds.toSet())
    init{require(this.kinds.isNotEmpty())}
    fun select(report:ConversationNotes,current:LocalTranscript,guard:()->Unit={}):ConversationNotes{
        guard()
        require(report.totalSegments==current.segments.size)
        val selected=report.notes.filter{it.kind in kinds}.onEach{
            guard()
            require(QuestionEvidence.matches(current,it.evidence)){"Source changed"}
        }
        guard()
        return report.copy(notes=Collections.unmodifiableList(selected))
    }
    companion object{
        val ALL=ConversationAnalysisTemplate(NoteKind.entries.toSet())
        val COMMITMENTS=ConversationAnalysisTemplate(setOf(NoteKind.DECISION,NoteKind.PROMISE,NoteKind.REQUEST,
            NoteKind.QUESTION,NoteKind.OPEN_QUESTION))
        val DETAILS=ConversationAnalysisTemplate(setOf(NoteKind.DATE,NoteKind.AMOUNT,NoteKind.ADDRESS))
        /** Separate detailed outline without changing existing saved category selections. */
        val OUTLINE=ConversationAnalysisTemplate(setOf(NoteKind.DETAIL))
        val ENTITIES=ConversationAnalysisTemplate(setOf(NoteKind.PERSON,NoteKind.ORGANIZATION))
    }
}
