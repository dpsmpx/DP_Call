package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.RemoteIceCandidates
import com.dpsmpx.dpcall.call.RemoteIceCandidateFields
import com.dpsmpx.dpcall.signaling.SignalCodec
import org.junit.Assert.*
import org.junit.Test

class RemoteIceCandidatesTest{
    @Test fun queuedCandidatesWaitForDescription(){
        val buffer=RemoteIceCandidates()
        assertFalse(buffer.accept("late"))
        assertEquals(0,buffer.appliedCount)
        val applied=mutableListOf<String>()
        buffer.onDescriptionSet(listOf("sdp")){if(buffer.accept(it))applied.add(it)}
        assertEquals(listOf("sdp","late"),applied)
        assertEquals(2,buffer.appliedCount)
    }
    @Test fun descriptionCandidatesPrecedeQueuedDuplicates(){
        val buffer=RemoteIceCandidates()
        assertFalse(buffer.accept("b"))
        assertFalse(buffer.accept("a"))
        assertFalse(buffer.accept("b"))
        val applied=mutableListOf<String>()
        buffer.onDescriptionSet(listOf("a","c","a")){if(buffer.accept(it))applied.add(it)}
        assertEquals(listOf("a","c","b"),applied)
        assertFalse(buffer.accept("a"))
    }
    @Test fun pendingLimitPreservesDescriptionPriority(){
        val buffer=RemoteIceCandidates(2)
        assertFalse(buffer.accept("old1"))
        assertFalse(buffer.accept("old2"))
        assertFalse(buffer.accept("ignored"))
        val applied=mutableListOf<String>()
        buffer.onDescriptionSet(listOf("sdp")){if(buffer.accept(it))applied.add(it)}
        assertEquals(listOf("sdp","old1"),applied)
        assertFalse(buffer.accept("new"))
    }
    @Test fun defaultAppliedLimitIsExactlyTwiceWireLimit(){
        val buffer=RemoteIceCandidates()
        buffer.onDescriptionSet(emptyList()){}
        repeat(SignalCodec.MAX_CANDIDATES*2){assertTrue(buffer.accept("c$it"))}
        assertFalse(buffer.accept("extra"))
        assertFalse(buffer.accept("c0"))
        assertEquals(SignalCodec.MAX_CANDIDATES*2,buffer.appliedCount)
    }
    @Test fun resetClearsBothSetsAndDescription(){
        val buffer=RemoteIceCandidates(1)
        buffer.onDescriptionSet(emptyList()){}
        assertTrue(buffer.accept("same"))
        buffer.reset()
        assertEquals(0,buffer.appliedCount)
        assertFalse(buffer.accept("same"))
        buffer.onDescriptionSet(emptyList()){assertTrue(buffer.accept(it))}
        assertEquals(1,buffer.appliedCount)
    }
    @Test fun duplicateDescriptionDoesNotReapply(){
        val buffer=RemoteIceCandidates()
        buffer.onDescriptionSet(listOf("a")){assertTrue(buffer.accept(it))}
        buffer.onDescriptionSet(listOf("a","b")){assertEquals(it=="b",buffer.accept(it))}
        assertEquals(2,buffer.appliedCount)
    }
    @Test fun parseLegacyAndModernWithoutChangingPayload(){
        assertEquals(RemoteIceCandidateFields("0",0,"candidate legacy"),RemoteIceCandidateFields.parse("candidate legacy"))
        assertEquals(RemoteIceCandidateFields("audio",3,"candidate|extra"),RemoteIceCandidateFields.parse("audio|3|candidate|extra"))
        assertEquals(RemoteIceCandidateFields("audio",0,"candidate"),RemoteIceCandidateFields.parse("audio|bad|candidate"))
        assertEquals(RemoteIceCandidateFields("0",0,"audio|1"),RemoteIceCandidateFields.parse("audio|1"))
    }
    @Test fun typeLabelIsUnchanged(){
        assertEquals("relay",RemoteIceCandidateFields.type("candidate typ relay"))
        assertEquals("?",RemoteIceCandidateFields.type("candidate"))
    }
}
