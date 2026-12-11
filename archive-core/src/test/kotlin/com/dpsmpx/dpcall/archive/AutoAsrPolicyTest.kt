// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class AutoAsrPolicyTest{
    private val hash="a".repeat(64)
    private val ids=List(3){UUID.randomUUID()}
    private val auto=AutoAsrPolicy(AutoAsrPolicy.Mode.AFTER_IMPORT)
    private val queue=PendingAsrQueue(hash,ids,automatic=true)
    @Test fun defaultManualDoesNotQueue(){
        assertNull(AutoAsrPolicy.enqueue(AutoAsrPolicy(),null,hash,ids).queue)
    }
    @Test fun createsAndDeduplicatesAutomaticQueue(){
        val q=AutoAsrPolicy.enqueue(auto,null,hash,ids+ids).queue!!
        assertTrue(q.automatic);assertEquals(ids,q.ids)
    }
    @Test fun preservesCheckpointWhenAppending(){
        val q=queue.advanceSkipped()
        val more=UUID.randomUUID()
        val next=AutoAsrPolicy.enqueue(auto,q,hash,listOf(ids[0],more)).queue!!
        assertEquals(1,next.skipped);assertEquals(1,next.completed);assertEquals(ids+more,next.ids)
    }
    @Test fun manualOrDifferentModelNeverModified(){
        for(q in listOf(queue.copy(automatic=false),queue.copy(modelHash="b".repeat(64)))){
            val d=AutoAsrPolicy.enqueue(auto,q,hash,listOf(UUID.randomUUID()))
            assertTrue(d.deferred);assertEquals(q,d.queue)
        }
    }
    @Test fun oversizedQueueIsDeferred(){
        val full=List(PendingAsrQueue.MAX_RECORDS){UUID.randomUUID()}
        assertTrue(AutoAsrPolicy.enqueue(auto,null,hash,full+ids).deferred)
    }
    @Test fun authorizationCallPlaybackAndChargingGates(){
        assertTrue(AutoAsrPolicy.canStart(auto,queue,true,false,true,0,true))
        assertFalse(AutoAsrPolicy.canStart(auto,queue,false,false,true,0,true))
        assertFalse(AutoAsrPolicy.canStart(auto,queue,true,true,true,0,true))
        assertFalse(AutoAsrPolicy.canStart(auto,queue,true,false,false,0,true))
        assertFalse(AutoAsrPolicy.canStart(auto,queue,true,false,true,0,false))
        assertFalse(AutoAsrPolicy.canStart(auto,queue.copy(automatic=false),true,false,true,0,true))
    }
    @Test fun scheduledHourAndCompletedQueue(){
        val p=auto.copy(mode=AutoAsrPolicy.Mode.SCHEDULED,hour=23,chargingOnly=false)
        assertTrue(AutoAsrPolicy.canStart(p,queue,true,false,true,23,false))
        assertFalse(AutoAsrPolicy.canStart(p,queue,true,false,true,0,false))
        assertFalse(AutoAsrPolicy.canStart(p,queue.copy(completed=3),true,false,true,23,false))
    }
    @Test fun automaticFlagRoundTrips(){
        val out=ByteArrayOutputStream()
        PendingQueueCodec.write(queue,out)
        assertEquals(queue,PendingQueueCodec.read(ByteArrayInputStream(out.toByteArray())))
    }
}
