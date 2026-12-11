// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Public schedule only. No queue or recording information. */
object AsrReminderSchedule{
    fun next(now:Instant,zone:ZoneId,hour:Int,lastDate:LocalDate?=null):Instant{
        require(hour in 0..23)
        val today=now.atZone(zone).toLocalDate()
        for(i in 0L..7L){
            val date=today.plusDays(i)
            if(date==lastDate)continue
            val local=date.atTime(hour,0)
            val offsets=zone.rules.getValidOffsets(local)
            if(offsets.isEmpty())continue
            val candidate=local.toInstant(offsets.first())
            if(candidate>now)return candidate
        }
        error("No scheduled hour")
    }
    fun due(now:Instant,planned:Instant,zone:ZoneId,hour:Int,lastDate:LocalDate?):Boolean{
        if(hour !in 0..23||now<planned||now>=planned.plusSeconds(3600))return false
        val local=planned.atZone(zone)
        return local.hour==hour&&local.minute==0&&local.second==0&&
            now.atZone(zone).toLocalDate()==local.toLocalDate()&&local.toLocalDate()!=lastDate
    }
}
