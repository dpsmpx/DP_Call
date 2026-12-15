// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

enum class FallbackCause { TECHNICAL, BUSY, REJECTED }

/** Separate explicit opt-ins. Never interpret a localized status as a reason. */
data class FallbackReasons(val technical:Boolean=true,val busy:Boolean=false,val rejected:Boolean=false){
    fun permits(cause:FallbackCause?):Boolean=when(cause){
        FallbackCause.TECHNICAL -> technical
        FallbackCause.BUSY -> busy
        FallbackCause.REJECTED -> rejected
        null -> false
    }
    fun intersect(other:FallbackReasons)=FallbackReasons(technical&&other.technical,busy&&other.busy,rejected&&other.rejected)
    fun any()=technical||busy||rejected
}

object FallbackCausePolicy {
    /** Android Telecom REJECTED is local rejection of an incoming call, not remote refusal. */
    fun sim(error:Boolean,busy:Boolean):FallbackCause?=when{
        error&&!busy -> FallbackCause.TECHNICAL
        busy&&!error -> FallbackCause.BUSY
        else -> null
    }
    fun peerTerminal(outgoing:Boolean,active:Boolean,connectedAt:Long,identity:Long?,
                     cause:FallbackCause?,reasons:FallbackReasons):Long? =
        identity?.takeIf{it>0&&outgoing&&active&&connectedAt==0L&&reasons.permits(cause)}
}
