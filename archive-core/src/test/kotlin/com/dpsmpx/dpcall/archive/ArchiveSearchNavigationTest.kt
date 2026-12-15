// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CancellationException

class ArchiveSearchNavigationTest{
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private val row=TranscriptSegment(100,200,"Договор подписан","Speaker 1")
    private val hit=TranscriptHit(UUID.randomUUID(),row.startMs,row.endMs,row.text,row.speaker)
    private fun transcript(vararg rows:TranscriptSegment)=LocalTranscript(model,rows.toList())
    @Test fun exactIndex(){assertEquals(1,ArchiveSearchNavigation.exactIndex(hit,transcript(row.copy(startMs=0,endMs=50),row)))}
    @Test fun changedText(){assertNull(ArchiveSearchNavigation.exactIndex(hit,transcript(row.copy(text="Договор отменён"))))}
    @Test fun changedStart(){assertNull(ArchiveSearchNavigation.exactIndex(hit,transcript(row.copy(startMs=101))))}
    @Test fun changedEnd(){assertNull(ArchiveSearchNavigation.exactIndex(hit,transcript(row.copy(endMs=201))))}
    @Test fun changedSpeaker(){assertNull(ArchiveSearchNavigation.exactIndex(hit,transcript(row.copy(speaker=null))))}
    @Test fun duplicateRejected(){assertNull(ArchiveSearchNavigation.exactIndex(hit,transcript(row,row)))}
    @Test fun emptyTranscript(){assertNull(ArchiveSearchNavigation.exactIndex(hit,transcript()))}
    @Test fun sameTextDifferentTimeIsNotAmbiguous(){
        assertEquals(0,ArchiveSearchNavigation.exactIndex(hit,transcript(row,row.copy(startMs=300,endMs=400))))
    }
    @Test fun cancellationPropagates(){
        assertThrows(CancellationException::class.java){ArchiveSearchNavigation.exactIndex(hit,transcript(row)){throw CancellationException()}}
    }
    @Test fun revocationPropagates(){
        assertThrows(SecurityException::class.java){ArchiveSearchNavigation.exactIndex(hit,transcript(row)){throw SecurityException()}}
    }
    @Test fun boundedInput(){
        assertEquals(512,ArchiveSearchInput("a".repeat(512)).query.length)
        assertThrows(IllegalArgumentException::class.java){ArchiveSearchInput("a".repeat(513))}
        assertThrows(IllegalArgumentException::class.java){ArchiveSearchInput(fileQuery="a".repeat(257))}
        assertThrows(IllegalArgumentException::class.java){ArchiveSearchInput(speaker=-2)}
    }
    @Test fun validPositionPreserved(){assertEquals(ArchiveSearchPosition(3,17),ArchiveSearchPosition(3,17).clamped(5))}
    @Test fun shrunkResultPosition(){assertEquals(ArchiveSearchPosition(1,0),ArchiveSearchPosition(3,17).clamped(2))}
    @Test fun emptyAndInvalidPosition(){
        assertEquals(ArchiveSearchPosition(),ArchiveSearchPosition(3,17).clamped(0))
        assertThrows(IllegalArgumentException::class.java){ArchiveSearchPosition(-1,0)}
        assertThrows(IllegalArgumentException::class.java){ArchiveSearchPosition(0,-1)}
    }
}
