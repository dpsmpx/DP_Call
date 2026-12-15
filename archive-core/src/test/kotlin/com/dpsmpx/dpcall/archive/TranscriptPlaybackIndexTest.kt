// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class TranscriptPlaybackIndexTest{
    private val id=UUID.randomUUID()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private fun row(start:Long,end:Long)=TranscriptSegment(start,end,"test")
    private fun index(vararg rows:TranscriptSegment)=TranscriptPlaybackIndex(LocalTranscript(model,rows.toList()))
    @Test fun halfOpenBoundaries(){
        val x=index(row(100,200),row(200,300))
        assertEquals(0,x.activeAt(100));assertEquals(0,x.activeAt(199))
        assertEquals(1,x.activeAt(200));assertNull(x.activeAt(300))
    }
    @Test fun gaps(){val x=index(row(100,200),row(400,500));assertNull(x.activeAt(0));assertNull(x.activeAt(250))}
    @Test fun emptyAndNegative(){assertNull(index().activeAt(0));assertNull(index(row(0,10)).activeAt(-1))}
    @Test fun overlappingEarliest(){
        val x=index(row(0,500),row(100,200),row(200,600))
        assertEquals(0,x.activeAt(150));assertEquals(2,x.activeAt(500))
    }
    @Test fun equalStarts(){
        val x=index(row(0,100),row(0,200))
        assertEquals(0,x.activeAt(0));assertEquals(1,x.activeAt(100))
    }
    @Test fun zeroDurationSkipped(){
        val x=index(row(0,0),row(100,100),row(100,200))
        assertNull(x.activeAt(0));assertEquals(2,x.activeAt(100))
    }
    @Test fun largeTimings(){
        val x=index(row(Long.MAX_VALUE-10,Long.MAX_VALUE))
        assertEquals(0,x.activeAt(Long.MAX_VALUE-1));assertNull(x.activeAt(Long.MAX_VALUE))
    }
    @Test fun indexedMatchesLinearReference(){
        val rows=List(5000){i->row(i.toLong()*10,i.toLong()*10+(i%17)*10)}
        val x=index(*rows.toTypedArray())
        for(ms in 0L..50_100L step 37){
            val expected=rows.indexOfFirst{ms>=it.startMs&&ms<it.endMs}.takeIf{it>=0}
            assertEquals(expected,x.activeAt(ms))
        }
    }
    @Test fun repeatExactInterval(){
        val x=PlaybackRepeat.from(id,3,row(100,200),1000)!!
        assertEquals(id,x.recordingId);assertEquals(3,x.segmentIndex);assertEquals(100L,x.startMs);assertEquals(200L,x.endMs)
    }
    @Test fun repeatBoundary(){
        val x=PlaybackRepeat.from(id,0,row(100,200),200)!!
        assertTrue(x.contains(100));assertFalse(x.contains(200));assertFalse(x.boundaryReached(199));assertTrue(x.boundaryReached(200))
    }
    @Test fun noZeroRepeat(){assertNull(PlaybackRepeat.from(id,0,row(10,10),100))}
    @Test fun noOutOfDurationRepeat(){assertNull(PlaybackRepeat.from(id,0,row(10,101),100))}
    @Test fun invalidPlayerDurationAndIndex(){
        assertNull(PlaybackRepeat.from(id,-1,row(0,1),10))
        assertNull(PlaybackRepeat.from(id,0,row(0,1),0))
        assertNull(PlaybackRepeat.from(id,0,row(0,1),Int.MAX_VALUE.toLong()+1))
    }
    @Test fun recordAndSegmentIdentity(){
        val x=PlaybackRepeat.from(id,0,row(10,20),100)
        assertNotEquals(x,PlaybackRepeat.from(UUID.randomUUID(),0,row(10,20),100))
        assertNotEquals(x,PlaybackRepeat.from(id,1,row(10,20),100))
    }
}
