// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class CallCoexistencePolicyTest{
    @Test fun idleAllowsArchiveAndPeer(){
        assertTrue(CallCoexistencePolicy.allowNewPeer(false,false))
        assertTrue(CallCoexistencePolicy.allowArchive(false,false))
    }
    @Test fun managedOwnerBlocksEvenWithoutPeer(){
        assertFalse(CallCoexistencePolicy.allowNewPeer(false,true))
        assertFalse(CallCoexistencePolicy.allowArchive(false,true))
    }
    @Test fun activePeerBlocksBoth(){
        assertFalse(CallCoexistencePolicy.allowNewPeer(true,false))
        assertFalse(CallCoexistencePolicy.allowArchive(true,false))
    }
    @Test fun overlapBlocksBoth(){
        assertFalse(CallCoexistencePolicy.allowNewPeer(true,true))
        assertFalse(CallCoexistencePolicy.allowArchive(true,true))
    }
}
