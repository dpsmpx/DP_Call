// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Mode

class OutgoingPeerRoutePolicyTest {
    private val code = "A".repeat(51)+"0"
    private val peer = PhonePeerLink(code,1L)
    private fun allowed(expected:PhonePeerLink?=peer,live:List<PhonePeerLink> = listOf(peer),
        mode:Mode?=Mode.PREFER_P2P,free:Boolean=true,foreground:Boolean=true,epoch:Boolean=true,carrier:Boolean=true)=
        OutgoingPeerRoutePolicy.allowed(code,expected,live,mode,free,foreground,epoch,carrier)
    @Test fun exactKnownPeerAllowed(){assertTrue(allowed())}
    @Test fun simOnlyNeverDispatchesP2p(){assertFalse(allowed(mode=Mode.SIM_ONLY))}
    @Test fun unknownModeFailsClosed(){assertFalse(allowed(mode=null))}
    @Test fun removedPeerRejected(){assertFalse(allowed(live=emptyList()))}
    @Test fun recreatedPeerRejected(){assertFalse(allowed(live=listOf(peer.copy(createdAt=2L))))}
    @Test fun duplicatePeerRejected(){assertFalse(allowed(live=listOf(peer,peer)))}
    @Test fun caseVariantDuplicateRejected(){assertFalse(allowed(live=listOf(peer,peer.copy(code=code.lowercase()))))}
    @Test fun unknownDirectActionPermittedOnlyWhileUnknown(){assertTrue(allowed(expected=null,live=emptyList()));assertFalse(allowed(expected=null))}
    @Test fun sessionChangeRejected(){assertFalse(allowed(free=false))}
    @Test fun backgroundRejected(){assertFalse(allowed(foreground=false))}
    @Test fun invalidatedEpochRejected(){assertFalse(allowed(epoch=false))}
    @Test fun carrierMismatchRejected(){assertFalse(allowed(carrier=false))}
    @Test fun pauseResumeDoesNotRestoreOldEpoch(){val e=RouteActionEpoch();val old=e.capture();e.invalidate();assertFalse(e.valid(old));assertTrue(e.valid(e.capture()))}
    @Test fun duplicateDispatchTokenInvalidated(){val e=RouteActionEpoch();val old=e.capture();assertTrue(e.valid(old));e.invalidate();assertFalse(e.valid(old))}
}
