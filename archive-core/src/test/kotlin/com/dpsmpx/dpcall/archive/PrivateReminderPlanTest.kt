// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import com.dpsmpx.dpcall.archive.tasks.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test
class PrivateReminderPlanTest {
    private val zone=ZoneId.of("UTC")
    private val now=Instant.parse("2026-12-10T00:00:00Z")
    private val date=LocalDate.of(2026,12,11)
    private fun task(title:String)=newPrivateTask(TaskDraft(title,date=date,time=LocalTime.NOON,reminder=15),CallTaskKind.TASK,100)
    @Test fun projectionDeduplicatesAndExcludesPrivateData() {
        val a=task("секрет");val b=task("другое")
        val plan=PrivateReminderPlan.from(PrivateTaskLedger(listOf(a,b)),zone,now)
        assertEquals(listOf(Instant.parse("2026-12-11T11:45:00Z").toEpochMilli()),plan.instants)
        assertFalse(plan.encode().contains(a.task.id));assertFalse(plan.encode().contains("секрет"))
        assertEquals(plan,PrivateReminderPlan.decode(plan.encode()))
    }
    @Test fun completedExpiredAndPermanentExcluded() {
        val done=task("done").let{it.copy(task=it.task.copy(done=true,doneAt=100))}
        val expired=task("expired").let{it.copy(task=it.task.copy(date=date.minusDays(2)))}
        val permanent=newPrivateTask(TaskDraft("private",permanent=true,remindAfterDays=1),CallTaskKind.TASK,100)
        assertTrue(PrivateReminderPlan.from(PrivateTaskLedger(listOf(done,expired,permanent)),zone,now).instants.isEmpty())
    }
    @Test fun partitionConsumesOnlyDueTimes() {
        val plan=PrivateReminderPlan("UTC",listOf(10,20,30))
        val (due,next)=plan.partition(20)
        assertTrue(due);assertEquals(listOf(30L),next.instants);assertFalse(next.partition(20).first)
    }
    @Test fun zoneChangesWallClockProjection() {
        val ledger=PrivateTaskLedger(listOf(task("a")))
        val utc=PrivateReminderPlan.from(ledger,zone,now)
        val berlin=PrivateReminderPlan.from(ledger,ZoneId.of("Europe/Berlin"),now)
        assertEquals(3600000L,utc.instants.single()-berlin.instants.single())
    }
    @Test fun malformedProjectionRejected() {
        for(value in listOf("2|UTC|1","1|UTC|2,1","1|UTC|1,1","1|UTC|-1","1|bogus|1"))
            assertThrows(Exception::class.java){PrivateReminderPlan.decode(value)}
    }
    @Test fun repeatCompletionReplacesSchedule() {
        val a=task("a").let{it.copy(task=it.task.copy(repeat=TaskRepeat.Daily))}
        val ledger=PrivateTaskLedger(listOf(a))
        val first=PrivateReminderPlan.from(ledger,zone,now)
        val next=PrivateReminderPlan.from(ledger.complete(a.task.id,date,now.toEpochMilli()),zone,now)
        assertEquals(86400000L,next.instants.single()-first.instants.single())
    }
}
