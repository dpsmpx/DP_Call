// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class RecordingStartPermitTest {
    @Test fun noGrantNoClaim(){
        val p=RecordingStartPermit(3,{100L})
        assertFalse(p.canClaim(3));assertFalse(p.claim(3));assertFalse(p.active())
    }
    @Test fun claimRequiresExactCallGeneration(){
        val p=RecordingStartPermit(3,{100L})
        assertTrue(p.renew(100))
        assertFalse(p.claim(4));assertTrue(p.claim(3))
        assertTrue(p.active());assertFalse(p.claim(3))
    }
    @Test fun expiredAuthWindowCannotBeClaimedEvenWithFreshConsent(){
        var now=100L
        val p=RecordingStartPermit(3,{now},2000)
        p.renew(now);now=2200;p.renew(now)
        assertFalse(p.claim(3))
    }
    @Test fun closingRevokesClaimAndPreventsRearm(){
        var now=100L
        val p=RecordingStartPermit(3,{now})
        p.renew(now);assertTrue(p.claim(3))
        p.close();now+=1000
        assertFalse(p.active());assertFalse(p.renew(now));assertFalse(p.claim(3))
    }
    @Test fun duplicateSnapshotNeverExtendsLease(){
        var now=100L
        val p=RecordingStartPermit(3,{now})
        p.renew(now);p.claim(3)
        now=6000;assertFalse(p.renew(100));assertTrue(p.active())
        now=8100;assertFalse(p.active());assertFalse(p.renew(now))
    }
    @Test fun liveRenewalAllowsClaimedSessionPastAuthWindow(){
        var now=100L
        val p=RecordingStartPermit(3,{now},1000)
        p.renew(now);p.claim(3)
        now=2100;assertTrue(p.renew(now))
        assertTrue(p.active());assertFalse(p.canClaim(3))
    }
    @Test fun clockRollbackInvalidatesLease(){
        var now=100L
        val p=RecordingStartPermit(3,{now})
        p.renew(now);p.claim(3)
        now=99;assertFalse(p.active())
        now=200;assertFalse(p.renew(now))
    }
}
