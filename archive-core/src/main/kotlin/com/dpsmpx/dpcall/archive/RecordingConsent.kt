// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Separate from presence: a report of ACTIVE is never permission to capture. */
enum class ConsentAction { REQUEST, ALLOW, DENY, REVOKE, STOP, PING, RENEW }
data class ConsentMessage(val action: ConsentAction, val id: String) {
    init { require(validId(id)) }
    fun encode(): String = PREFIX + action.name.lowercase(java.util.Locale.ROOT) + ":" + id
    companion object {
        const val PREFIX = "consent:v1:"
        private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
        private fun validId(id:String) = idPattern.matches(id)
        fun decode(raw:String):ConsentMessage? {
            if(raw.length > 80 || !raw.startsWith(PREFIX)) return null
            val parts=raw.removePrefix(PREFIX).split(':')
            if(parts.size!=2 || !validId(parts[1])) return null
            val action=ConsentAction.values().firstOrNull{it.name.lowercase(java.util.Locale.ROOT)==parts[0]} ?: return null
            return ConsentMessage(action,parts[1])
        }
    }
}

enum class ConsentPhase { NONE, PENDING, GRANTED }

/**
 * Session-only, independent inbound and outbound consent.
 * Owner must serialize calls on the call-control thread, bind this object to the
 * authenticated ordered data channel, invoke disconnect on channel loss/hold/end,
 * and check mayCapture before EVERY capture enqueue. No audio or identity on wire.
 * ALLOW is generated only by explicit local approval, after the notice is shown.
 * Outgoing grant is a short lease, extended only by a matching PING/RENEW exchange.
 */
class RecordingConsent(
    private val elapsedMs:()->Long,
    private val send:(String)->Boolean,
    private val newId:()->String={UUID.randomUUID().toString()},
    private val requestTtlMs:Long=30_000,
    private val leaseMs:Long=8_000,
    private val heartbeatMs:Long=2_000
) {
    init { require(requestTtlMs>0 && heartbeatMs>0 && leaseMs>heartbeatMs) }
    private data class Slot(val id:String,val phase:ConsentPhase,val at:Long)
    private var outgoing:Slot?=null
    private var incoming:Slot?=null
    private var connected=false
    private var lastPing:Long?=null
    private var awaitingRenewal=false
    // IDs from a completed incoming request cannot be reused on this channel.
    // Bound the set; after exhaustion require a new channel rather than evicting.
    private val seenIncoming=HashSet<String>()
    private fun fresh(at:Long,ttl:Long,now:Long)=now>=at && now-at<ttl
    private fun transmit(action:ConsentAction,id:String):Boolean {
        if(!connected) return false
        val ok=try{send(ConsentMessage(action,id).encode())}catch(_:Exception){false}
        if(!ok) disconnect()
        return ok
    }
    fun connect() {
        disconnect()
        connected=true
    }
    fun disconnect() {
        connected=false
        outgoing=null
        incoming=null
        lastPing=null
        awaitingRenewal=false
        seenIncoming.clear()
    }
    private fun expire(now:Long=elapsedMs()) {
        outgoing?.let {
            if(!fresh(it.at,if(it.phase==ConsentPhase.PENDING)requestTtlMs else leaseMs,now)) {
                outgoing=null
                lastPing=null
                awaitingRenewal=false
            }
        }
        incoming?.let {
            if(!fresh(it.at,if(it.phase==ConsentPhase.PENDING)requestTtlMs else leaseMs,now)) incoming=null
        }
    }
    fun outgoingPhase():ConsentPhase {expire();return outgoing?.phase ?: ConsentPhase.NONE}
    fun incomingPhase():ConsentPhase {expire();return incoming?.phase ?: ConsentPhase.NONE}
    fun incomingRequestId():String? {expire();return incoming?.takeIf{it.phase==ConsentPhase.PENDING}?.id}
    fun mayCapture():Boolean = connected && outgoingPhase()==ConsentPhase.GRANTED
    /** Exact peer ALLOW/RENEW receipt time; control thread only. */
    fun outgoingGrantAtMs():Long? {expire();return outgoing?.takeIf{connected && it.phase==ConsentPhase.GRANTED}?.at}
    fun request():Boolean {
        expire()
        if(!connected || outgoing!=null)return false
        val id=newId()
        val message=ConsentMessage(ConsentAction.REQUEST,id)
        outgoing=Slot(id,ConsentPhase.PENDING,elapsedMs())
        if(!transmit(message.action,id))return false
        return true
    }
    /** UI must pass the displayed request ID, not implicitly approve the latest request. */
    fun decide(id:String,allow:Boolean):Boolean {
        expire()
        val slot=incoming ?: return false
        if(!connected || slot.id!=id || slot.phase!=ConsentPhase.PENDING)return false
        incoming=if(allow)Slot(id,ConsentPhase.GRANTED,elapsedMs()) else null
        return transmit(if(allow)ConsentAction.ALLOW else ConsentAction.DENY,id)
    }
    fun revoke():Boolean {
        expire()
        val id=incoming?.id ?: return false
        incoming=null
        return transmit(ConsentAction.REVOKE,id)
    }
    fun stop():Boolean {
        expire()
        val id=outgoing?.id ?: return false
        outgoing=null
        lastPing=null
        awaitingRenewal=false
        return transmit(ConsentAction.STOP,id)
    }
    /** Call on a bounded timer (e.g. every 2s), including while capture is paused. */
    fun tick() {
        val now=elapsedMs()
        expire(now)
        val slot=outgoing?.takeIf{it.phase==ConsentPhase.GRANTED} ?: return
        val previous=lastPing
        if(previous==null || !fresh(previous,heartbeatMs,now)) {
            // At most one outstanding renewal; an unsolicited RENEW cannot extend the lease.
            if(awaitingRenewal)return
            lastPing=now
            awaitingRenewal=true
            transmit(ConsentAction.PING,slot.id)
        }
    }
    /** True for recognized protocol messages, even when stale/ignored. */
    fun receive(raw:String):Boolean {
        val message=ConsentMessage.decode(raw) ?: return false
        if(!connected)return true
        val now=elapsedMs()
        expire(now)
        val id=message.id
        val out=outgoing?.takeIf{it.id==id}
        val inc=incoming?.takeIf{it.id==id}
        when(message.action) {
            ConsentAction.REQUEST -> {
                if(id !in seenIncoming && seenIncoming.size<256) {
                    seenIncoming.add(id)
                    if(incoming==null)incoming=Slot(id,ConsentPhase.PENDING,now)
                    else transmit(ConsentAction.DENY,id)
                }
            }
            ConsentAction.ALLOW -> if(out?.phase==ConsentPhase.PENDING) {
                outgoing=Slot(id,ConsentPhase.GRANTED,now)
                lastPing=null
                awaitingRenewal=false
            }
            ConsentAction.DENY,ConsentAction.REVOKE -> if(out!=null) {
                outgoing=null;lastPing=null;awaitingRenewal=false
            }
            ConsentAction.STOP -> if(inc!=null)incoming=null
            ConsentAction.PING -> if(inc?.phase==ConsentPhase.GRANTED) {
                incoming=Slot(id,ConsentPhase.GRANTED,now)
                transmit(ConsentAction.RENEW,id)
            }
            ConsentAction.RENEW -> if(out?.phase==ConsentPhase.GRANTED && awaitingRenewal) {
                outgoing=Slot(id,ConsentPhase.GRANTED,now)
                awaitingRenewal=false
            }
        }
        return true
    }
}
