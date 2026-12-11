// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ImportAsrEnqueuerTest{
    private val hash="a".repeat(64)
    private val auto=AutoAsrPolicy(AutoAsrPolicy.Mode.AFTER_IMPORT)
    @Test fun manualModeNeverReadsOrWritesQueue(){
        val e=ImportAsrEnqueuer(AutoAsrPolicy(),hash,{error("read")},{error("write")})
        e.recordAdded(UUID.randomUUID());e.flush()
    }
    @Test fun writesBoundedGroupsAndFlushesTail(){
        var q:PendingAsrQueue?=null;var writes=0
        val e=ImportAsrEnqueuer(auto,hash,{q},{q=it;writes++})
        val ids=List(65){UUID.randomUUID()}
        ids.forEach(e::recordAdded)
        assertEquals(2,writes);assertEquals(64,q!!.ids.size)
        e.flush();assertEquals(3,writes);assertEquals(ids,q!!.ids)
    }
    @Test fun preservesExistingProgress(){
        val id=UUID.randomUUID()
        var q=PendingAsrQueue(hash,listOf(id),1,recognized=1,automatic=true)
        val e=ImportAsrEnqueuer(auto,hash,{q},{q=it})
        val next=UUID.randomUUID()
        e.recordAdded(next);e.flush()
        assertEquals(listOf(id,next),q.ids);assertEquals(1,q.recognized)
    }
    @Test fun deduplicatesAcrossFlushes(){
        var q:PendingAsrQueue?=null;var writes=0
        val e=ImportAsrEnqueuer(auto,hash,{q},{q=it;writes++})
        val id=UUID.randomUUID()
        e.recordAdded(id);e.recordAdded(id);e.flush()
        e.recordAdded(id);e.flush()
        assertEquals(1,writes);assertEquals(listOf(id),q!!.ids)
    }
    @Test fun manualQueueNeverModified(){
        val q=PendingAsrQueue(hash,listOf(UUID.randomUUID()))
        val e=ImportAsrEnqueuer(auto,hash,{q},{error("write")})
        e.recordAdded(UUID.randomUUID());e.flush()
        assertTrue(e.deferred)
    }
    @Test fun writeFailureRetainsPendingGroupForRetry(){
        var fail=true
        var q:PendingAsrQueue?=null
        val e=ImportAsrEnqueuer(auto,hash,{q},{if(fail)error("disk");q=it})
        val id=UUID.randomUUID()
        e.recordAdded(id)
        assertThrows(IllegalStateException::class.java){e.flush()}
        fail=false;e.flush()
        assertEquals(listOf(id),q!!.ids)
    }
    @Test fun overflowDefersWithoutChangingQueue(){
        val q=PendingAsrQueue(hash,List(PendingAsrQueue.MAX_RECORDS){UUID.randomUUID()},automatic=true)
        val e=ImportAsrEnqueuer(auto,hash,{q},{error("write")})
        e.recordAdded(UUID.randomUUID());e.flush()
        assertTrue(e.deferred)
    }
}
