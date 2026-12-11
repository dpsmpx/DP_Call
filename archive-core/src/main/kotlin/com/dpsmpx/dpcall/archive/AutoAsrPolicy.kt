// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Automatic queue is explicit opt-in; settings contain no recording IDs. */
data class AutoAsrPolicy(val mode:Mode=Mode.MANUAL,val hour:Int=2,val chargingOnly:Boolean=true,val minimumBattery:Int=30){
    enum class Mode{MANUAL,AFTER_IMPORT,SCHEDULED}
    init{require(hour in 0..23);require(minimumBattery in BATTERY_OPTIONS)}
    data class Decision(val queue:PendingAsrQueue?,val deferred:Boolean=false)
    enum class PowerBlock{CHARGING,BATTERY,POWER_SAVER,THERMAL,UNKNOWN}
    data class Power(val charging:Boolean?,val batteryPercent:Int?,val saver:Boolean?,val severeThermal:Boolean?)
    fun powerBlock(power:Power):PowerBlock?{
        if(power.severeThermal==true)return PowerBlock.THERMAL
        if(power.saver==true)return PowerBlock.POWER_SAVER
        if(chargingOnly&&power.charging==false)return PowerBlock.CHARGING
        val percent=power.batteryPercent
        if(percent!=null&&percent in 0..100&&percent<minimumBattery)return PowerBlock.BATTERY
        if(percent==null||percent !in 0..100||power.saver==null||power.severeThermal==null||
            (chargingOnly&&power.charging==null))return PowerBlock.UNKNOWN
        return null
    }
    companion object{
        val BATTERY_OPTIONS=listOf(15,30,50,80)
        fun enqueue(policy:AutoAsrPolicy,current:PendingAsrQueue?,hash:String,added:List<UUID>):Decision{
            if(policy.mode==Mode.MANUAL||added.isEmpty())return Decision(current)
            if(current!=null&&(!current.automatic||current.modelHash!=hash))return Decision(current,true)
            val ids=(current?.ids.orEmpty()+added).distinct()
            if(ids.size>PendingAsrQueue.MAX_RECORDS)return Decision(current,true)
            return Decision(current?.copy(ids=ids)?:PendingAsrQueue(hash,ids,automatic=true))
        }
        fun canStart(policy:AutoAsrPolicy,queue:PendingAsrQueue,authorizedForeground:Boolean,
                     occupied:Boolean,callsPermit:Boolean,localHour:Int,charging:Boolean):Boolean=
            policy.mode!=Mode.MANUAL&&queue.automatic&&queue.remaining>0&&authorizedForeground&&
                !occupied&&callsPermit&&(!policy.chargingOnly||charging)&&localHour in 0..23&&
                (policy.mode!=Mode.SCHEDULED||localHour==policy.hour)
    }
}
