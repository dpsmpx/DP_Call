// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

enum class ManagedCallEndReason { LOCAL, REMOTE, MISSED, REJECTED, BUSY, ERROR, CANCELED, UNKNOWN }

/** Monotonic time observed by this service instance, not the complete carrier duration. */
data class ManagedCallTiming(val startedAtMs:Long?=null,val endedAtMs:Long?=null){
    fun observe(phase:ManagedCallPhase,nowMs:Long):ManagedCallTiming{
        if(nowMs<0)return this
        return when(phase){
            ManagedCallPhase.ACTIVE,ManagedCallPhase.HOLDING->
                ManagedCallTiming(startedAtMs?:nowMs,null)
            ManagedCallPhase.DISCONNECTING,ManagedCallPhase.DISCONNECTED->
                if(startedAtMs==null||endedAtMs!=null)this
                else copy(endedAtMs=nowMs.coerceAtLeast(startedAtMs))
            else->this
        }
    }
    fun elapsedSeconds(nowMs:Long):Long?{
        val start=startedAtMs?:return null
        return ((endedAtMs?:nowMs).coerceAtLeast(start)-start)/1000L
    }
    companion object{
        fun format(seconds:Long):String{
            val s=seconds.coerceAtLeast(0)
            return if(s>=3600)String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60)
                else String.format(Locale.ROOT,"%02d:%02d",s/60,s%60)
        }
    }
}
