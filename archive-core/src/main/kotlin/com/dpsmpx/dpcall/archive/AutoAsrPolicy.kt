// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Automatic queue is explicit opt-in; settings contain no recording IDs. */
data class AutoAsrPolicy(val mode:Mode=Mode.MANUAL,val hour:Int=2,val chargingOnly:Boolean=true){
    enum class Mode{MANUAL,AFTER_IMPORT,SCHEDULED}
    init{require(hour in 0..23)}
    data class Decision(val queue:PendingAsrQueue?,val deferred:Boolean=false)
    companion object{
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
