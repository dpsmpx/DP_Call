// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.concurrent.atomic.AtomicBoolean

/** Bounded monotonic sampling; any denial permanently revokes this one-run gate.
 * Event-driven revocation never waits for the sampler's monitor. */
class AsrConditionGate(private val elapsedMs:()->Long,private val sample:()->Boolean){
    private val revoked=AtomicBoolean(false)
    private var sampledAt:Long?=null
    fun revoke(){revoked.set(true)}
    @Synchronized fun allowed(force:Boolean=false):Boolean{
        if(revoked.get())return false
        val now=elapsedMs()
        val previous=sampledAt
        if(previous!=null){
            if(now<previous||now-previous<0){revoke();return false}
            if(!force&&now-previous<1000L)return !revoked.get()
        }
        val ok=try{sample()}catch(_:Exception){false}
        if(!ok){revoke();return false}
        sampledAt=now
        return !revoked.get()
    }
}
object AsrProgressBucket{
    /** No private counts in notifications; at most eleven updates per run. */
    fun of(completed:Int,total:Int):Int{
        require(total>0&&completed in 0..total)
        return ((completed.toLong()*10/total)*10).toInt()
    }
}
