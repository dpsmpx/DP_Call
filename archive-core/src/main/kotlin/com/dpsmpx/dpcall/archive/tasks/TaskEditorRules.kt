// SPDX-License-Identifier: GPL-3.0-only
// Editing rules adapted from DP Clock TasksUi.kt, 52067de9ce64b36809ab661894aa6b505dfa2619.
package com.dpsmpx.dpcall.archive.tasks

import java.time.*
import java.util.UUID

enum class RepeatKind { NONE, DAILY, WEEKLY, MONTHLY, YEARLY }
fun TaskRepeat.kind(): RepeatKind = when (this) {
    TaskRepeat.None -> RepeatKind.NONE
    TaskRepeat.Daily -> RepeatKind.DAILY
    is TaskRepeat.Weekly -> RepeatKind.WEEKLY
    is TaskRepeat.Monthly -> RepeatKind.MONTHLY
    is TaskRepeat.Yearly -> RepeatKind.YEARLY
}

/** Explicit user input; never infer or overwrite completion and evidence. */
data class TaskDraft(
    val title:String = "", val note:String = "", val date:LocalDate? = null,
    val time:LocalTime? = null, val reminder:Int? = null,
    val repeat:RepeatKind = RepeatKind.NONE, val permanent:Boolean = false,
    val urgency:TaskLevel = TaskLevel.NONE, val difficulty:TaskLevel = TaskLevel.NONE,
    val remindLate:Boolean = false, val remindAfterDays:Int? = null
) {
    fun applyTo(base:Task): Task {
        require(title.trim().isNotBlank() && title.length<=Task.MAX_TITLE && note.length<=Task.MAX_NOTE)
        require(date==null || date.year in 1900..9999)
        require(reminder==null || reminder in TaskRules.REMINDERS)
        require(remindAfterDays==null || remindAfterDays in TaskHistory.AFTER_DAYS)
        require(!permanent || !base.done)
        val due=if(permanent) null else date
        val recurrence=if(due==null) TaskRepeat.None else when(repeat) {
            RepeatKind.NONE -> TaskRepeat.None
            RepeatKind.DAILY -> TaskRepeat.Daily
            RepeatKind.WEEKLY -> (base.repeat as? TaskRepeat.Weekly)?.takeIf{base.date==due} ?: TaskRepeat.Weekly(emptySet())
            RepeatKind.MONTHLY -> if(base.date==due && base.repeat is TaskRepeat.Monthly) base.repeat else TaskRepeat.Monthly(due.dayOfMonth)
            RepeatKind.YEARLY -> if(base.date==due && base.repeat is TaskRepeat.Yearly) base.repeat else TaskRepeat.Yearly(due.monthValue,due.dayOfMonth)
        }
        val late=permanent && remindLate
        val after=if(permanent) remindAfterDays else null
        return base.copy(title=title.trim(),note=note.trim(),date=due,time=if(due==null) null else time,
            reminder=if(due==null) null else reminder,repeat=recurrence,permanent=permanent,
            urgency=urgency,difficulty=difficulty,remindLate=late,remindAfterDays=after,
            nudged=if(base.remindLate!=late || base.remindAfterDays!=after || base.permanent!=permanent) null else base.nudged)
    }
    companion object {
        fun from(t:Task)=TaskDraft(t.title,t.note,t.date,t.time,t.reminder,t.repeat.kind(),t.permanent,
            t.urgency,t.difficulty,t.remindLate,t.remindAfterDays)
    }
}
fun newPrivateTask(draft:TaskDraft,kind:CallTaskKind,nowMs:Long,id:UUID=UUID.randomUUID()):CallTask {
    require(nowMs>=0)
    return CallTask(draft.applyTo(Task(id.toString(),"",createdAt=nowMs)),kind)
}
fun PrivateTaskLedger.plannedReminder(row:CallTask,zone:ZoneId,now:Instant):CallTaskRules.PrivateReminder? =
    CallTaskRules.reminder(row,zone,now,marks.filter{it.taskId==row.task.id}.map{it.at})
