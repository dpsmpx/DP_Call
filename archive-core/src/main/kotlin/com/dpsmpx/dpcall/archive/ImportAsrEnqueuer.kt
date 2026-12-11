// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Caller serializes imports and queue writes. Only committed Added results enter
 * this bounded buffer. Flush after completion and while still authorized on cancel. */
class ImportAsrEnqueuer(
    private val policy:AutoAsrPolicy,
    private val hash:String,
    private val read:()->PendingAsrQueue?,
    private val write:(PendingAsrQueue)->Unit
){
    private val pending=LinkedHashSet<UUID>()
    var deferred=false
        private set
    fun record(result:ImportResult){
        if(result is ImportResult.Added)recordAdded(result.recording.id)
    }
    internal fun recordAdded(id:UUID){
        if(policy.mode==AutoAsrPolicy.Mode.MANUAL)return
        if(deferred)return
        pending.add(id)
        if(pending.size>=CHECKPOINT_SIZE)flush()
    }
    fun flush(){
        if(pending.isEmpty())return
        val current=read()
        val decision=AutoAsrPolicy.enqueue(policy,current,hash,pending.toList())
        val next=decision.queue
        if(next!=null&&next!=current)write(next)
        deferred=deferred||decision.deferred
        pending.clear()
    }
    companion object{const val CHECKPOINT_SIZE=32}
}
