// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

enum class PcmDirection { LOCAL, REMOTE }
enum class PcmOffer { ACCEPTED, INACTIVE, INVALID, BUSY, FULL }
data class PcmFrame(val direction:PcmDirection,val timestampNanos:Long,val sampleRate:Int,
                    val channels:Int,val frames:Int,val bytes:Int)

/**
 * Bounded PCM16 handoff, not a recorder. A session is an opaque capability;
 * the control thread must create it only after authenticated consent and
 * close it on loss of consent, mute/hold or transport change.
 * Callbacks never block, allocate a frame, perform IO or retain native memory.
 * A consumer must independently enforce consent before writing any data.
 */
class PcmCaptureBuffer(private val capacityPerDirection:Int=32,private val maxFrameBytes:Int=4096) {
    init { require(capacityPerDirection in 1..128 && maxFrameBytes in 2..8192) }
    class Session internal constructor() {
        internal val drops=AtomicLong()
        fun droppedFrames():Long=drops.get()
    }
    private class Slot(bytes:Int) {
        val data=ByteArray(bytes)
        var timestamp=0L
        var rate=0
        var channels=0
        var frames=0
        var length=0
    }
    private class Lane(capacity:Int,bytes:Int) {
        val slots=Array(capacity){Slot(bytes)}
        var head=0
        var size=0
        var lastTimestamp:Long?=null
        fun clear(){
            slots.forEach{it.data.fill(0);it.length=0}
            head=0;size=0;lastTimestamp=null
        }
    }
    private val local=Lane(capacityPerDirection,maxFrameBytes)
    private val remote=Lane(capacityPerDirection,maxFrameBytes)
    private val lock=ReentrantLock()
    @Volatile private var active:Session?=null
    private fun lane(direction:PcmDirection)=if(direction==PcmDirection.LOCAL)local else remote
    fun open():Session=lock.withLock {
        check(active==null){"Capture session already open"}
        local.clear();remote.clear()
        Session().also{active=it}
    }
    /** Synchronously discard all buffered PCM and reject stale callbacks. */
    fun close(session:Session)=lock.withLock {
        if(active===session){
            active=null
            session.drops.addAndGet((local.size+remote.size).toLong())
            local.clear();remote.clear()
        }
    }
    private fun dropped(session:Session,result:PcmOffer):PcmOffer {
        session.drops.incrementAndGet()
        return result
    }
    /** Input position/limit are not modified; copies only the remaining PCM bytes. */
    fun offer(session:Session,direction:PcmDirection,timestampNanos:Long,sampleRate:Int,
              channels:Int,frames:Int,source:ByteBuffer):PcmOffer {
        if(active!==session)return PcmOffer.INACTIVE
        if(sampleRate !in 8_000..48_000 || channels !in 1..2 || frames !in 1..(sampleRate/50))
            return dropped(session,PcmOffer.INVALID)
        val length=frames*channels*2
        if(length>maxFrameBytes || source.remaining()!=length)return dropped(session,PcmOffer.INVALID)
        if(!lock.tryLock())return dropped(session,PcmOffer.BUSY)
        try {
            if(active!==session)return PcmOffer.INACTIVE
            val l=lane(direction)
            val previous=l.lastTimestamp
            if(previous!=null && timestampNanos<previous)return dropped(session,PcmOffer.INVALID)
            if(l.size==capacityPerDirection)return dropped(session,PcmOffer.FULL)
            val slot=l.slots[(l.head+l.size)%capacityPerDirection]
            val position=source.position()
            for(i in 0 until length)slot.data[i]=source.get(position+i)
            slot.timestamp=timestampNanos;slot.rate=sampleRate;slot.channels=channels
            slot.frames=frames;slot.length=length
            l.lastTimestamp=timestampNanos
            l.size++
            return PcmOffer.ACCEPTED
        } finally {lock.unlock()}
    }
    /** Consumer only. Caller owns the scratch and must wipe it after use. */
    fun poll(session:Session,direction:PcmDirection,destination:ByteArray):PcmFrame?=lock.withLock {
        if(active!==session)return@withLock null
        val l=lane(direction)
        if(l.size==0)return@withLock null
        val slot=l.slots[l.head]
        require(destination.size>=slot.length){"PCM scratch too small"}
        slot.data.copyInto(destination,endIndex=slot.length)
        val frame=PcmFrame(direction,slot.timestamp,slot.rate,slot.channels,slot.frames,slot.length)
        slot.data.fill(0);slot.length=0
        l.head=(l.head+1)%capacityPerDirection
        l.size--
        frame
    }
}
