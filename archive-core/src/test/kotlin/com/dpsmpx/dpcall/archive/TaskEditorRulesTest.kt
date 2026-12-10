// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import com.dpsmpx.dpcall.archive.tasks.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.UUID

class TaskEditorRulesTest {
    private val date=LocalDate.of(2026,12,31)
    private fun row()=newPrivateTask(TaskDraft("задача"),CallTaskKind.TASK,100)
    @Test fun noDueClearsOrphanSchedule() {
        val t=TaskDraft("задача",time=LocalTime.NOON,reminder=15,repeat=RepeatKind.DAILY).applyTo(row().task)
        assertNull(t.time);assertNull(t.reminder);assertEquals(TaskRepeat.None,t.repeat)
    }
    @Test fun repeatAnchoredToDueDate() {
        val t=TaskDraft("задача",date=date,repeat=RepeatKind.MONTHLY).applyTo(row().task)
        assertEquals(TaskRepeat.Monthly(31),t.repeat)
        assertEquals(LocalDate.of(2027,1,31),TaskRules.complete(t,date,200).date)
        val y=TaskDraft("задача",date=LocalDate.of(2028,2,29),repeat=RepeatKind.YEARLY).applyTo(row().task)
        assertEquals(LocalDate.of(2029,2,28),TaskRules.complete(y,y.date!!,200).date)
    }
    @Test fun editPreservesIdentityEvidenceAndCompletion() {
        val evidence=TaskEvidence(UUID.randomUUID(),2,5)
        val base=row().let{it.copy(evidence=evidence,task=it.task.copy(done=true,doneAt=500))}
        val edited=PrivateTaskLedger(listOf(base)).edit(base.task.id,TaskDraft("изменено",note="заметка"),CallTaskKind.AGREEMENT).tasks.single()
        assertEquals(base.task.id,edited.task.id);assertEquals(100L,edited.task.createdAt)
        assertEquals(evidence,edited.evidence);assertEquals(500L,edited.task.doneAt)
        assertEquals(CallTaskKind.AGREEMENT,edited.kind)
    }
    @Test fun permanentHistoryCannotBeDiscarded() {
        val t=newPrivateTask(TaskDraft("постоянная",permanent=true,remindAfterDays=3),CallTaskKind.TASK,100)
        val ledger=PrivateTaskLedger(listOf(t)).complete(t.task.id,date,300)
        assertThrows(IllegalArgumentException::class.java){ledger.edit(t.task.id,TaskDraft("обычная"),CallTaskKind.TASK)}
        val changed=ledger.edit(t.task.id,TaskDraft.from(t.task).copy(title="другое",remindAfterDays=7),CallTaskKind.PROMISE)
        assertEquals(ledger.marks,changed.marks)
    }
    @Test fun reminderPreviewUsesClockRules() {
        val t=newPrivateTask(TaskDraft("срок",date=date,time=LocalTime.NOON,reminder=15),CallTaskKind.TASK,100)
        assertEquals(Instant.parse("2026-12-31T11:45:00Z"),
            PrivateTaskLedger(listOf(t)).plannedReminder(t,ZoneId.of("UTC"),Instant.parse("2026-12-30T00:00:00Z"))!!.at)
    }
    @Test fun sortAndValidation() {
        val a=row();val b=newPrivateTask(TaskDraft("Б",urgency=TaskLevel.HIGH),CallTaskKind.TASK,200)
        assertEquals(b,PrivateTaskLedger(listOf(a,b)).search("",sort=TaskSort.URGENCY).first())
        assertThrows(IllegalArgumentException::class.java){TaskDraft(" ",date=date).applyTo(a.task)}
        assertThrows(IllegalArgumentException::class.java){TaskDraft("A",date=date,reminder=123).applyTo(a.task)}
    }
}
