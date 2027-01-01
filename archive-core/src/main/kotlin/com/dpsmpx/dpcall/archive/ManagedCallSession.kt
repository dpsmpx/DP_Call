// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Main-thread owner gate. Delayed UI actions cannot operate on a replacement
 * Telecom service, even if a call identifier happened to be reused. */
class ManagedCallSession(private val newId:()->UUID={UUID.randomUUID()}) {
    private var owner:UUID?=null
    fun bind():UUID=newId().also{owner=it}
    fun owns(token:UUID):Boolean=owner==token
    fun release(token:UUID):Boolean{
        if(!owns(token))return false
        owner=null
        return true
    }
    fun dispatch(token:UUID,action:()->ManagedDispatch):ManagedDispatch =
        if(owns(token))try{action()}catch(_:Exception){ManagedDispatch.FAILED} else ManagedDispatch.STALE
}

/** Non-invasive observations. Availability of an AudioEffect implementation
 * is not evidence that it is connected to a cellular call's audio path. */
data class SimAudioCapabilities(
    val telephony:Boolean,
    val defaultDialer:Boolean,
    val captureAudioOutputPermission:Boolean,
    val acousticEchoCanceler:Boolean?,
    val noiseSuppressor:Boolean?,
    val automaticGainControl:Boolean?
) {
    // Static Android flags alone never establish an active bidirectional PCM path.
    val liveProcessingSupported:Boolean get()=false
}
