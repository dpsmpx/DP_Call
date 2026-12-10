// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

data class IncomingConsentState(val requestId:String?=null,val granted:Boolean=false)

/**
 * Receive-side integration for calls without a local recorder. Main/control thread only.
 * Consent is armed once after the authenticated call and ordered channel are ready.
 * Any interruption permanently disarms it for this call: an ICE restart can retain the
 * same SCTP queue, so resetting replay history and accepting delayed requests is unsafe.
 */
class IncomingCallConsent(elapsedMs:()->Long,send:(String)->Boolean) {
    private val protocol=RecordingConsent(elapsedMs,send)
    private var armed=false
    private var blocked=false
    fun ready(authenticatedConnected:Boolean,channelOpen:Boolean) {
        if(blocked)return
        if(armed && (!authenticatedConnected || !channelOpen)){interrupt();return}
        if(!armed && authenticatedConnected && channelOpen){
            protocol.connect();armed=true
        }
    }
    fun receive(raw:String):Boolean {
        if(!raw.startsWith(ConsentMessage.PREFIX))return false
        if(armed && !blocked)protocol.receive(raw)
        return true
    }
    fun snapshot():IncomingConsentState {
        if(!armed || blocked)return IncomingConsentState()
        return IncomingConsentState(protocol.incomingRequestId(),protocol.incomingPhase()==ConsentPhase.GRANTED)
    }
    fun decide(id:String,allow:Boolean):Boolean =
        armed && !blocked && protocol.decide(id,allow)
    fun revoke():Boolean = armed && !blocked && protocol.revoke()
    fun interrupt() {
        if(blocked)return
        blocked=true
        if(armed)protocol.revoke()
        protocol.disconnect()
        armed=false
    }
    /** Only after invalidating callbacks from the old peer connection. */
    fun newCall(){
        interrupt()
        blocked=false
    }
}
