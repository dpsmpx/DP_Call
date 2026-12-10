// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks
import java.time.Instant
import java.time.ZoneId

/** Only anonymous times and zone leave the encrypted ledger. No task IDs or text. */
data class PrivateReminderPlan(val zone:String,val instants:List<Long>) {
    init {
        ZoneId.of(zone)
        require(instants.size<=20_000 && instants.all{it>=0})
        require(instants.zipWithNext().all{(a,b)->a<b})
    }
    fun partition(now:Long):Pair<Boolean,PrivateReminderPlan> =
        (instants.firstOrNull()?.let{it<=now}==true) to copy(instants=instants.filter{it>now})
    fun encode():String="1|"+zone+"|"+instants.joinToString(",")
    companion object {
        fun decode(value:String):PrivateReminderPlan {
            require(value.length<=440_000)
            val fields=value.split('|',limit=3)
            require(fields.size==3 && fields[0]=="1")
            val times=if(fields[2].isEmpty()) emptyList() else fields[2].split(',').also{require(it.size<=20_000)}.map(String::toLong)
            return PrivateReminderPlan(fields[1],times)
        }
        fun from(ledger:PrivateTaskLedger,zone:ZoneId,now:Instant):PrivateReminderPlan =
            PrivateReminderPlan(zone.id,ledger.tasks.asSequence().filterNot{it.task.permanent}
                .mapNotNull{TaskRules.reminderAt(it.task,zone,now)?.toEpochMilli()}.distinct().sorted().toList())
    }
}
