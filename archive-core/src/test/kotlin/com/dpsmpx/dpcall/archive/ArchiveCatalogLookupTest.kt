// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ArchiveCatalogLookupTest {
    private fun record(n: Int, name: String = "call-$n.wav") =
        ArchiveRecording(UUID(0,n.toLong()),name,1,"b".repeat(64),n.toLong(),null)
    private fun hit(n: Int) = TranscriptHit(UUID(0,n.toLong()),0,10,"text",null)

    @Test fun emptyHitsAndMissingRecord() {
        val records = listOf(record(1))
        assertTrue(ArchiveCatalog.recordsForHits(records,emptyList()).isEmpty())
        assertTrue(ArchiveCatalog.recordsForHits(emptyList(),listOf(hit(1))).isEmpty())
        assertTrue(ArchiveCatalog.recordsForHits(records,listOf(hit(2))).isEmpty())
    }

    @Test fun duplicatesRetainLastRecord() {
        val last = record(1,"last.wav")
        val actual = ArchiveCatalog.recordsForHits(listOf(record(1),record(2),last),listOf(hit(1),hit(1)))
        assertEquals(mapOf(last.id to last),actual)
    }

    @Test fun boundedByRequestedIdsOnLargeCatalog() {
        val records = (1..20000).map{record(it)}
        val hits = (1..200).map{hit(it*99)} + hit(99999) + hit(99)
        val wanted = hits.map{it.recordingId}.toSet()
        assertEquals(records.associateBy{it.id}.filterKeys{it in wanted},ArchiveCatalog.recordsForHits(records,hits))
        assertEquals(200,ArchiveCatalog.recordsForHits(records,hits).size)
    }

    @Test fun blankQueryReturnsOriginalList() {
        val rows = listOf(record(1),record(2))
        assertSame(rows,ArchiveCatalog.filter(rows," \t\r\n "))
    }

    @Test fun compiledPatternPreservesReferenceFiltering() {
        val rows = listOf(record(1,"Ёлка ЗВОНОК.wav"),record(2,"CALL 123.wav"),
            record(3,"Звонок\tдруг.wav"),record(4,"call\u00a0123.wav"))
        fun normalize(s:String)=s.lowercase(Locale.ROOT).replace('ё','е')
        for (query in listOf("", " ", "елка звонок", "ЗВОНОК\tдруг", "123 CALL", "call\u00a0123", "x", "звонок звонок")) {
            val terms=normalize(query).trim().split(Regex("\\s+")).filter{it.isNotEmpty()}
            val expected=if(terms.isEmpty())rows else rows.filter{row->normalize(row.displayName).let{name->terms.all{it in name}}}
            assertEquals(expected,ArchiveCatalog.filter(rows,query))
        }
    }
}
