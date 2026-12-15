// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** A paid SIM retry is not authorized by this policy. Only the already-linked P2P route
 * can be retried, after a positively identified terminal technical SIM setup error. */
object AutomaticReversePolicy {
    const val COUNTDOWN_SECONDS=5
    const val START_WINDOW_MS=8_000L
    fun consentAvailable(global:Boolean,technical:Boolean,scopedPeer:PhonePeerLink?,mode:ContactRoutePolicy.Mode?):Boolean =
        global&&technical&&scopedPeer?.valid()==true&&mode!=null&&SimFallbackTracker.permits(mode)
    fun canBegin(offer:SimFallbackTracker.Offer,now:Long):Boolean{
        val removedAt=offer.expires-60_000L
        return offer.attempt.automatic&&offer.cause==FallbackCause.TECHNICAL&&
            now>=removedAt&&now-removedAt<=START_WINDOW_MS&&now<offer.expires-COUNTDOWN_SECONDS*1000L
    }
    fun canContinue(offer:SimFallbackTracker.Offer,now:Long,global:Boolean,technical:Boolean,
                    mode:ContactRoutePolicy.Mode?,role:Boolean,sessionFree:Boolean,foreground:Boolean,
                    epochValid:Boolean,identityValid:Boolean,signalOnline:Boolean,microphone:Boolean):Boolean=
        offer.attempt.automatic&&offer.cause==FallbackCause.TECHNICAL&&
            now>=offer.expires-60_000L&&now<offer.expires&&
            consentAvailable(global,technical,offer.attempt.peer,mode)&&role&&sessionFree&&foreground&&
            epochValid&&identityValid&&signalOnline&&microphone
}
