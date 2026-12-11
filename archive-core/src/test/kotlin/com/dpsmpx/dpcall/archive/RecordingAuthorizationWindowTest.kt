// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class RecordingAuthorizationWindowTest {
    @Test fun tokensAreDistinctAcrossAttempts(){
        assertNotEquals(RecordingStartPermit(1,{0L}).token,RecordingStartPermit(1,{0L}).token)
    }
    @Test fun waitingWindowExpiresWithoutConsent(){
        var now=100L
        val p=RecordingStartPermit(1,{now},1000)
        assertTrue(p.claimWindowOpen());now=1100;assertFalse(p.claimWindowOpen())
        p.renew(now);assertFalse(p.canClaim(1))
    }
    @Test fun claimedPermitCannotBeReopened(){
        val p=RecordingStartPermit(1,{100L})
        p.renew(100);assertTrue(p.claim(1));assertFalse(p.claimWindowOpen());assertTrue(p.active())
    }
    @Test fun revokedPermitCannotAuthorize(){
        val p=RecordingStartPermit(1,{100L});p.renew(100);p.close()
        assertFalse(p.claimWindowOpen());assertFalse(p.claim(1))
    }
    @Test fun rollbackClosesClaimWindow(){
        var now=100L;val p=RecordingStartPermit(1,{now})
        now=99;assertFalse(p.claimWindowOpen())
    }
}
