// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.concurrent.atomic.AtomicReference

/**
 * Single-use in-process handoff for a specific authenticated call attempt.
 * Not authentication by itself: preparation STILL requires AuthorizedArchive's
 * live foreground policy. No archive key, password or read access is retained.
 * Control thread renews only with the verified consent anchor.
 */
class RecordingStartPermit(val generation:Int,private val elapsedMs:()->Long,
                           private val authWindowMs:Long=60_000L) {
    private enum class State { WAITING, CLAIMED, CLOSED }
    private val state=AtomicReference(State.WAITING)
    val lease=CaptureLease(elapsedMs)
    private val issued=elapsedMs()
    init { require(authWindowMs in 1..120_000L) }
    fun renew(anchor:Long):Boolean{
        if(state.get()==State.CLOSED)return false
        // Duplicate snapshots are expected; do not extend their grant.
        return lease.grant(anchor)
    }
    fun canClaim(currentGeneration:Int):Boolean{
        val now=elapsedMs()
        return currentGeneration==generation && state.get()==State.WAITING &&
            now>=issued && now-issued<authWindowMs && lease.allowed()
    }
    fun claim(currentGeneration:Int):Boolean{
        if(!canClaim(currentGeneration))return false
        return state.compareAndSet(State.WAITING,State.CLAIMED)
    }
    fun active():Boolean=state.get()==State.CLAIMED && lease.allowed()
    fun close(){state.set(State.CLOSED);lease.revoke()}
}
