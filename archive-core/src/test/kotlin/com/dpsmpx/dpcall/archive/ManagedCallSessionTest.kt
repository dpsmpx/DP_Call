// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ManagedCallSessionTest{
    @Test fun replacementRejectsOldUiActions(){
        val s=ManagedCallSession();val old=s.bind();val current=s.bind()
        var calls=0
        assertEquals(ManagedDispatch.STALE,s.dispatch(old){calls++;ManagedDispatch.SENT})
        assertEquals(ManagedDispatch.SENT,s.dispatch(current){calls++;ManagedDispatch.SENT})
        assertEquals(1,calls)
    }
    @Test fun staleReleaseDoesNotClearCurrentOwner(){
        val s=ManagedCallSession();val old=s.bind();val current=s.bind()
        assertFalse(s.release(old));assertTrue(s.owns(current))
    }
    @Test fun releaseRejectsAllFormerActions(){
        val s=ManagedCallSession();val id=s.bind()
        assertTrue(s.release(id));assertFalse(s.release(id))
        assertEquals(ManagedDispatch.STALE,s.dispatch(id){error("must not dispatch")})
    }
    @Test fun unboundNeverDispatches(){
        assertEquals(ManagedDispatch.STALE,ManagedCallSession().dispatch(UUID.randomUUID()){error("must not dispatch")})
    }
    @Test fun platformCommandFailureDoesNotEscapeOwnerGate(){
        val s=ManagedCallSession();val id=s.bind()
        assertEquals(ManagedDispatch.FAILED,s.dispatch(id){error("platform failure")})
        assertTrue(s.owns(id))
        assertEquals(ManagedDispatch.SENT,s.dispatch(id){ManagedDispatch.SENT})
    }
    @Test fun effectsAndPrivilegeDoNotProveLiveBackend(){
        val c=SimAudioCapabilities(true,true,true,true,true,true)
        assertFalse(c.liveProcessingSupported)
    }
    @Test fun unknownEffectsRemainUnknown(){
        val c=SimAudioCapabilities(false,false,false,null,null,null)
        assertNull(c.acousticEchoCanceler);assertNull(c.noiseSuppressor);assertNull(c.automaticGainControl)
        assertFalse(c.liveProcessingSupported)
    }
}
