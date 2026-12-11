// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

class CallTaskRulesTest {
    private val proposal = TaskProposal(UUID.randomUUID(), CallTaskKind.PROMISE, "Перезвонить", evidence = TaskEvidence(UUID.randomUUID(), 100, 400))

    @Test fun explicitConfirmationKeepsEvidenceAndUserEdits() {
        val edited = Task(proposal.id.toString(), "Позвонить завтра", date = LocalDate.of(2026,12,11), time = LocalTime.NOON, reminder = 15)
        val confirmed = CallTaskRules.confirm(proposal, edited, 123L)
        assertEquals(proposal.evidence,confirmed.evidence)
        assertEquals(CallTaskKind.PROMISE,confirmed.kind)
        assertEquals(edited.copy(createdAt = 123L),confirmed.task)
        val reminder = CallTaskRules.reminder(confirmed,ZoneId.of("UTC"),Instant.parse("2026-12-10T00:00:00Z"))
        assertEquals(CallTaskRules.PrivateReminder(edited.id,Instant.parse("2026-12-11T11:45:00Z")),reminder)
    }

    @Test fun noReminderByDefaultAndMismatchedIdRejected() {
        val task = Task(proposal.id.toString(),proposal.title)
        val confirmed = CallTaskRules.confirm(proposal,task,1)
        assertNull(CallTaskRules.reminder(confirmed,ZoneId.of("UTC"),Instant.EPOCH))
        assertThrows(IllegalArgumentException::class.java) { CallTaskRules.confirm(proposal,task.copy(id="other"),1) }
        assertThrows(IllegalArgumentException::class.java) { CallTaskRules.confirm(proposal,task.copy(reminder=15),1) }
    }

    @Test fun invalidEvidenceRejected() {
        assertThrows(IllegalArgumentException::class.java) { TaskEvidence(UUID.randomUUID(),5,4) }
    }
}
