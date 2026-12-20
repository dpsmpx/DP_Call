// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks

import java.util.UUID
import java.time.Instant
import java.time.ZoneId

enum class CallTaskKind { TASK, PROMISE, AGREEMENT, OPEN_QUESTION }

/** Stable provenance without copying the complete conversation into task metadata. */
data class TaskEvidence(val recordingId: UUID, val startMs: Long, val endMs: Long) {
    init { require(startMs >= 0 && endMs >= startMs) }
}

/** Local ASR/AI can only create proposals, never confirmed tasks or scheduled reminders. */
data class TaskProposal(
    val id: UUID,
    val kind: CallTaskKind,
    val title: String,
    val note: String = "",
    val evidence: TaskEvidence,
    val sourceFingerprint: String? = null
) {
    init {
        require(title.isNotBlank() && title.length <= Task.MAX_TITLE)
        require(note.length <= Task.MAX_NOTE)
        require(sourceFingerprint == null || sourceFingerprint.matches(Regex("[0-9a-f]{64}")))
    }
}

/** A confirmed, user-editable task based on DP Clock's shared rules. */
data class CallTask(val task: Task, val kind: CallTaskKind, val evidence: TaskEvidence? = null,val sourceFingerprint:String?=null){
    init{require(sourceFingerprint==null||(evidence!=null&&sourceFingerprint.matches(Regex("[0-9a-f]{64}"))))}
}

object CallTaskRules {
    /** Must be called only after a deliberate authenticated UI confirmation.
     * Date, reminder, repetition and assignee are never inferred as confirmed facts. */
    fun confirm(proposal: TaskProposal, edited: Task, nowMs: Long): CallTask {
        require(edited.id == proposal.id.toString())
        require(edited.title.isNotBlank() && edited.title.length <= Task.MAX_TITLE && edited.note.length <= Task.MAX_NOTE)
        require(!edited.done && edited.doneAt == null)
        require(edited.reminder == null || edited.reminder in TaskRules.REMINDERS)
        require(edited.remindAfterDays == null || edited.remindAfterDays in TaskHistory.AFTER_DAYS)
        require(edited.date != null || (edited.time == null && edited.reminder == null && edited.repeat == TaskRepeat.None))
        require(!edited.permanent || (edited.date == null && edited.repeat == TaskRepeat.None))
        return CallTask(edited.copy(createdAt = nowMs, nudged = null), proposal.kind, proposal.evidence,proposal.sourceFingerprint)
    }

    /** The caller must enforce authorization for full details. OS notification data
     * is intentionally limited to an opaque ID and time; never export task text. */
    data class PrivateReminder(val taskId: String, val at: Instant)

    fun reminder(task: CallTask, zone: ZoneId, now: Instant, marks: List<Long> = emptyList()): PrivateReminder? {
        val at = if (task.task.permanent) TaskHistory.nudgeAt(task.task, marks, now, zone)
            else TaskRules.reminderAt(task.task, zone, now)
        return at?.let { PrivateReminder(task.task.id, it) }
    }
}
