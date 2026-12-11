// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AsrReminderScheduleTest{
    private val utc=ZoneId.of("UTC")
    private fun at(value:String)=Instant.parse(value)
    @Test fun schedulesTodayOrTomorrow(){
        assertEquals(at("2026-12-12T02:00:00Z"),AsrReminderSchedule.next(at("2026-12-12T01:00:00Z"),utc,2))
        assertEquals(at("2026-12-13T02:00:00Z"),AsrReminderSchedule.next(at("2026-12-12T02:00:00Z"),utc,2))
    }
    @Test fun deliveredDateNotRepeated(){
        assertEquals(at("2026-12-13T02:00:00Z"),AsrReminderSchedule.next(at("2026-12-12T01:00:00Z"),utc,2,LocalDate.parse("2026-12-12")))
    }
    @Test fun nonexistentDstHourSkipped(){
        assertEquals(at("2026-03-30T00:00:00Z"),AsrReminderSchedule.next(at("2026-03-28T23:00:00Z"),ZoneId.of("Europe/Berlin"),2))
    }
    @Test fun overlapUsesFirstOccurrence(){
        assertEquals(at("2026-10-25T00:00:00Z"),AsrReminderSchedule.next(at("2026-10-24T23:00:00Z"),ZoneId.of("Europe/Berlin"),2))
        assertEquals(at("2026-10-26T01:00:00Z"),AsrReminderSchedule.next(at("2026-10-25T00:30:00Z"),ZoneId.of("Europe/Berlin"),2))
    }
    @Test fun staleEarlyAndDuplicateDeliveryRejected(){
        val p=at("2026-12-12T02:00:00Z")
        assertFalse(AsrReminderSchedule.due(p.minusSeconds(1),p,utc,2,null))
        assertTrue(AsrReminderSchedule.due(p.plusSeconds(3599),p,utc,2,null))
        assertFalse(AsrReminderSchedule.due(p.plusSeconds(3600),p,utc,2,null))
        assertFalse(AsrReminderSchedule.due(p,p,utc,2,LocalDate.parse("2026-12-12")))
    }
    @Test fun wrongHourAndZoneRejected(){
        val p=at("2026-12-12T02:00:00Z")
        assertFalse(AsrReminderSchedule.due(p,p,utc,3,null))
        assertFalse(AsrReminderSchedule.due(p,p,ZoneId.of("Europe/Berlin"),2,null))
    }
    @Test fun invalidHourRejected(){
        assertThrows(IllegalArgumentException::class.java){AsrReminderSchedule.next(Instant.EPOCH,utc,24)}
    }
}
