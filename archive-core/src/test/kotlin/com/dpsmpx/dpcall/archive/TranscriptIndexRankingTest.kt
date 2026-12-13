// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.Locale
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class TranscriptIndexRankingTest{
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private val id=UUID(0,1)
    private fun build(lines:List<String>,speakers:List<String?> = List(lines.size){null},guard:()->Unit={}):TranscriptIndex{
        val index=TranscriptIndex(guard)
        index.add(id,LocalTranscript(model,lines.mapIndexed{i,s->TranscriptSegment(i*10L,i*10L+9,s,speakers[i])}),{false})
        return index
    }
    private fun words(text:String)=Regex("[\\p{L}\\p{N}]+").findAll(text.lowercase(Locale.ROOT).replace('ё','е')).map{it.value}.toList()
    @Test fun laterExactMatchesDisplaceEarlierNonPhrase(){
        val index=build(listOf("отчёт завтра","завтра отчёт","отчёт завтра","завтра отчёт"))
        try{assertEquals(listOf(10L,30L),index.search("завтра отчет",2).map{it.startMs})}finally{index.close()}
    }
    @Test fun nonPhraseFillsRemainingSlotsInOriginalOrder(){
        val index=build(listOf("отчёт завтра","завтра отчёт","отчёт завтра","не подходит"))
        try{
            assertEquals(listOf(10L,0L,20L),index.search("завтра отчет",3).map{it.startMs})
            assertEquals(listOf(10L),index.search("завтра отчет",3,TranscriptSearchFilter(phraseOnly=true)).map{it.startMs})
        }finally{index.close()}
    }
    @Test fun repeatedTermsAndUnicodeNormalization(){
        val index=build(listOf("Ёж идёт","Ёж ёж идёт","ёж идёт ёж"))
        try{
            assertEquals(listOf(10L,0L,20L),index.search("еж ёж").map{it.startMs})
            assertEquals(listOf(10L),index.search("еж еж",filter=TranscriptSearchFilter(phraseOnly=true)).map{it.startMs})
        }finally{index.close()}
    }
    @Test fun speakerAndRecordFiltersPreserveOrdering(){
        val index=build(listOf("a b","a b","b a"),listOf("speaker-1",null,"speaker-1"))
        try{
            index.add(UUID(0,2),LocalTranscript(model,listOf(TranscriptSegment(0,9,"a b","speaker-1"))),{false})
            assertEquals(listOf(0L,20L),index.search("a b",filter=TranscriptSearchFilter(setOf(id),speakerNumber=1)).map{it.startMs})
            assertEquals(listOf(10L),index.search("a b",filter=TranscriptSearchFilter(unknownSpeakerOnly=true)).map{it.startMs})
        }finally{index.close()}
    }
    @Test fun topKMatchesIndependentFullSortAcrossSyntheticCorpus(){
        val rnd=kotlin.random.Random(604)
        val vocab=listOf("альфа","бета","ГАММА","ёж","42","delta")
        val lines=List(1800){List(3+rnd.nextInt(8)){vocab[rnd.nextInt(vocab.size)]}.joinToString(" ")}
        val index=build(lines)
        try{
            for(query in listOf("альфа","альфа бета","бета альфа бета","ёж 42","delta гамма","absent")){
                val q=words(query)
                for(phraseOnly in listOf(false,true)){
                    val expected=lines.mapIndexedNotNull{i,line->
                        val w=words(line)
                        if(!w.containsAll(q))null else{
                            val exact=w.windowed(q.size).any{it==q}
                            if(phraseOnly&&!exact)null else i to if(exact)1 else 0
                        }
                    }.sortedWith(compareByDescending<Pair<Int,Int>>{it.second}.thenBy{it.first})
                    for(limit in listOf(1,2,17,200)){
                        assertEquals(expected.take(limit).map{it.first*10L},
                            index.search(query,limit,TranscriptSearchFilter(phraseOnly=phraseOnly)).map{it.startMs})
                    }
                }
            }
        }finally{index.close()}
    }
    @Test fun cancellationStillCheckedAfterTopKIsFull(){
        val index=build(List(50){"a"})
        var calls=0
        try{
            assertThrows(CancellationException::class.java){index.search("a",1,cancelled={++calls>10})}
            assertEquals(1,index.search("a",1).size)
        }finally{index.close()}
    }
    @Test fun authorizationStillCheckedAfterTopKIsFull(){
        var allow=true
        val index=build(List(50){"a"},guard={if(!allow)throw SecurityException("locked")})
        var calls=0
        try{
            assertThrows(SecurityException::class.java){index.search("a",1,cancelled={if(++calls==10)allow=false;false})}
        }finally{index.close()}
    }
    @Test fun emptyAndMissingTermsReturnNoResults(){
        val index=build(listOf("a b"))
        try{
            assertTrue(index.search("!").isEmpty())
            assertTrue(index.search("a missing").isEmpty())
            assertTrue(index.search((1..33).joinToString(" "){"t$it"}).isEmpty())
        }finally{index.close()}
    }
}
