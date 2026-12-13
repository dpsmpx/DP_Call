// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class TranscriptPostingTest {
    @Test fun emptyPosting() {
        val p = TranscriptPosting()
        assertEquals(0,p.size)
        assertFalse(p.contains(0))
    }
    @Test fun singletonAndDuplicate() {
        val p = TranscriptPosting()
        assertTrue(p.add(0))
        assertFalse(p.add(0))
        assertEquals(1,p.size)
        assertEquals(0,p[0])
        assertTrue(p.contains(0))
        assertFalse(p.contains(1))
    }
    @Test fun secondDistinctValuePreservesFirst() {
        val p = TranscriptPosting()
        assertTrue(p.add(5))
        assertTrue(p.add(12))
        assertFalse(p.add(12))
        assertEquals(listOf(5,12),(0 until p.size).map{p[it]})
        assertFalse(p.contains(7))
    }
    @Test fun growthAndDuplicatesMatchReference() {
        val p = TranscriptPosting()
        val expected = ArrayList<Int>()
        val rng = java.util.Random(512)
        var row = 0
        repeat(10000) {
            row += rng.nextInt(3)
            val added = expected.lastOrNull()!=row
            if(added) expected.add(row)
            assertEquals(added,p.add(row))
        }
        assertEquals(expected,(0 until p.size).map{p[it]})
        val set = expected.toHashSet()
        for(i in -1..row+1) assertEquals(i in set,p.contains(i))
    }
    @Test fun boundsAndUnusedTailSlots() {
        val p = TranscriptPosting()
        p.add(3);p.add(8)
        assertFalse(p.contains(0))
        assertFalse(p.contains(9))
        assertThrows(IllegalArgumentException::class.java){p[-1]}
        assertThrows(IllegalArgumentException::class.java){p[2]}
    }
    @Test fun sparseAndDenseTermsKeepOriginalRank() {
        val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
        val index=TranscriptIndex{}
        try {
            val lines=List(2500){"common term$it common"}
            val id=UUID(0,1)
            index.add(id,LocalTranscript(model,lines.mapIndexed{i,s->TranscriptSegment(i*10L,i*10L+9,s)}),{false})
            assertEquals(listOf(17500L),index.search("term1750 common").map{it.startMs})
            assertEquals((0..199).map{it*10L},index.search("common",200).map{it.startMs})
            assertTrue(index.search("term1 term2").isEmpty())
            assertEquals(listOf(24990L),index.search("common term2499 common",filter=TranscriptSearchFilter(phraseOnly=true)).map{it.startMs})
        } finally { index.close() }
    }
    @Test fun densePostingStillChecksCancellation() {
        val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
        val index=TranscriptIndex{}
        try {
            index.add(UUID(0,1),LocalTranscript(model,List(100){TranscriptSegment(it*10L,it*10L+9,"word")}),{false})
            var calls=0
            assertThrows(CancellationException::class.java){index.search("word",1,cancelled={++calls>20})}
        } finally { index.close() }
    }
    @Test fun canonicalSpeakerCodesMatchLegacy() {
        fun legacy(code:String?):Int?=code?.removePrefix("speaker-")?.toIntOrNull()
            ?.takeIf{it in 1..SpeakerLabels.MAX_SPEAKERS && code=="speaker-"+it}
        val variants=mutableListOf<String?>(null,"","speaker-01","speaker-+1","speaker-١","1"," speaker-1","speaker-1 ","SPEAKER-1")
        for(i in -20..100)variants.add("speaker-"+i)
        for(s in variants)assertEquals(legacy(s),SpeakerLabels.number(s))
        for(i in 1..SpeakerLabels.MAX_SPEAKERS){
            assertEquals("speaker-"+i,SpeakerLabels.code(i))
            assertEquals(i,SpeakerLabels.number(SpeakerLabels.code(i)))
        }
        assertThrows(IllegalArgumentException::class.java){SpeakerLabels.code(0)}
        assertThrows(IllegalArgumentException::class.java){SpeakerLabels.code(SpeakerLabels.MAX_SPEAKERS+1)}
    }
}
