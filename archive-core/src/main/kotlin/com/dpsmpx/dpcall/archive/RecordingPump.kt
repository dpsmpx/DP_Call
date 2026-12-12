// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * One call/one recording lease. Control thread publishes the exact peer grant
 * interval; renewal must originate from the verified consent protocol, not a timer.
 * Audio callbacks use only a lock-free snapshot and monotonic clock.
 * A revoked or expired lease can never be rearmed. Create a new instance for a
 * new explicit agreement. All times use the same elapsedRealtime clock.
 */
class CaptureLease(private val elapsedMs:()->Long) {
    private data class Grant(val at:Long,val until:Long)
    private sealed interface State {
        object Waiting:State
        data class Active(val grant:Grant):State
        object Closed:State
    }
    private val state=AtomicReference<State>(State.Waiting)
    fun grant(receivedAtMs:Long,ttlMs:Long=8000):Boolean{
        require(ttlMs in 1..8000)
        val now=elapsedMs()
        if(receivedAtMs<0 || now<receivedAtMs || now-receivedAtMs>=ttlMs)return false
        val until=try{Math.addExact(receivedAtMs,ttlMs)}catch(_:ArithmeticException){return false}
        while(true){
            val old=state.get()
            when(old){
                State.Closed->return false
                is State.Active->if(now<old.grant.at || now>=old.grant.until){
                    state.compareAndSet(old,State.Closed);return false
                }else if(receivedAtMs<=old.grant.at)return false
                State.Waiting->Unit
            }
            if(state.compareAndSet(old,State.Active(Grant(receivedAtMs,until))))return true
        }
    }
    fun allowed():Boolean{
        val current=state.get() as? State.Active ?: return false
        val now=elapsedMs()
        if(now>=current.grant.at && now<current.grant.until)return true
        state.compareAndSet(current,State.Closed)
        return false
    }
    fun revoke(){state.set(State.Closed)}
}

/** Bounded, single-use worker adapter around K4 and K8. No audio-thread IO.
 * One IO worker owns pump/finish/close. Native callbacks offer only while the
 * independently verified grant remains valid. Control thread may revoke or
 * stop before detaching callbacks. Unwritten queued audio is discarded and counted. */
class RecordingPump(private val writer:RecordingWriteSession,private val lease:CaptureLease):AutoCloseable {
    val journalId:UUID get()=writer.id
    private val buffer=PcmCaptureBuffer()
    private val session=buffer.open()
    private val scratch=ByteArray(4096)
    @Volatile private var accepting=true
    @Volatile private var localMuted=false
    @Volatile private var remoteMuted=false
    private var closed=false
    private var written=0L
    private var writtenLocal=0L
    private var writtenRemote=0L
    fun setMuted(direction:PcmDirection,muted:Boolean){
        if(direction==PcmDirection.LOCAL)localMuted=muted else remoteMuted=muted
        // Discard both lanes when mute starts rather than race a pending pre-mute frame.
        // This pump is single use; a new explicit consent/session is required to resume.
        if(muted)stopAccepting()
    }
    fun offer(direction:PcmDirection,timestampNanos:Long,rate:Int,channels:Int,frames:Int,pcm:ByteBuffer):PcmOffer{
        if(!isAccepting() ||
            (if(direction==PcmDirection.LOCAL)localMuted else remoteMuted))return PcmOffer.INACTIVE
        return buffer.offer(session,direction,timestampNanos,rate,channels,frames,pcm)
    }
    fun stopAccepting(){
        accepting=false
        writer.stopAccepting()
        buffer.close(session)
    }
    fun revoke(){lease.revoke();stopAccepting()}
    /** Returns frame count written in this batch; caller schedules bounded work. */
    fun pump():Int{
        check(!closed)
        if(!isAccepting()){stopAccepting();return 0}
        try{
            val local=writer.drain(buffer,session,PcmDirection.LOCAL,scratch,16)
            val remote=writer.drain(buffer,session,PcmDirection.REMOTE,scratch,16)
            writtenLocal+=local
            writtenRemote+=remote
            written+=local+remote
            return local+remote
        }catch(e:Exception){close();throw e}
    }
    /** IO worker only. Presence cannot be ACTIVE before both directions have been written. */
    fun hasBothDirections():Boolean=writtenLocal>0 && writtenRemote>0
    fun laneCounts():Pair<Long,Long> = writtenLocal to writtenRemote
    fun isAccepting():Boolean=accepting && lease.allowed() && writer.canAccept()
    fun writtenFrames():Long=written
    fun droppedFrames():Long=session.droppedFrames()
    fun finish():UUID{
        check(!closed)
        stopAccepting()
        try{return writer.finish(droppedFrames())}
        finally{close()}
    }
    override fun close(){
        if(closed)return
        closed=true;stopAccepting();scratch.fill(0);writer.close()
    }
}
