// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SystemCallHistoryTest{
    @get:Rule val folder=TemporaryFolder()
    private fun row(id:Long=1,date:Long=100,number:String?="+79991234567")=
        SystemCallEntry(id,date,5,SystemCallKind.INCOMING,number)
    @Test fun mergeKeepsOriginalAndDeduplicates(){
        val old=row()
        val result=SystemCallHistory.merge(listOf(old),listOf(old.copy(durationSec=99),row(2,200),row(2,200)))
        assertEquals(1,result.added);assertEquals(listOf(row(2,200),old),result.entries)
    }
    @Test fun reusedProviderIdAtDifferentDateRetained(){
        assertEquals(2,SystemCallHistory.merge(listOf(row()),listOf(row(date=200))).entries.size)
    }
    @Test fun privateAndInvalidNumbers(){
        assertNull(row(number=null).number)
        assertThrows(IllegalArgumentException::class.java){row(number="*100#")}
        assertThrows(IllegalArgumentException::class.java){row(number="123;ext=4")}
    }
    @Test fun formattedSearchAndNoHiddenCallerMatch(){
        assertTrue(SystemCallHistory.matches(row(),"+7 (999)"))
        assertFalse(SystemCallHistory.matches(row(number=null),"999"))
        assertFalse(SystemCallHistory.matches(row(),"*100#"))
    }
    @Test fun codecRoundTripAndTruncation(){
        val rows=listOf(row(),row(2,200,null))
        val out=ByteArrayOutputStream()
        SystemCallHistoryCodec.write(rows,out){}
        val bytes=out.toByteArray()
        assertEquals(rows,SystemCallHistoryCodec.read(ByteArrayInputStream(bytes)){})
        assertThrows(java.io.IOException::class.java){SystemCallHistoryCodec.read(ByteArrayInputStream(bytes.copyOf(bytes.size-1))){}}
    }
    @Test fun encryptedLedgerPersistsAndRejectsLockedAccess(){
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val policy=ArchiveSessionPolicy({0L});policy.authenticated()
        val a=AuthorizedArchive(EncryptedArchiveStore(root,key),policy)
        assertEquals(1,a.importSystemHistory(listOf(row())).added)
        assertEquals(0,a.importSystemHistory(listOf(row())).added)
        val bytes=Files.readAllBytes(root.resolve("system-call-history.enc"))
        assertFalse(String(bytes,Charsets.ISO_8859_1).contains("+79991234567"))
        val reopened=AuthorizedArchive(EncryptedArchiveStore(root,key),policy)
        assertEquals(listOf(row()),reopened.systemHistory())
        policy.revoke();assertThrows(SecurityException::class.java){reopened.systemHistory()}
    }
    @Test fun cancelledImportDoesNotReplaceLedger(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val policy=ArchiveSessionPolicy({0L});policy.authenticated()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),policy)
        a.importSystemHistory(listOf(row()))
        assertThrows(java.util.concurrent.CancellationException::class.java){a.importSystemHistory(listOf(row(2,200))){true}}
        assertEquals(listOf(row()),a.systemHistory())
    }
    @Test fun kindFilterAndNumberSearchCompose(){
        val incoming=row()
        val outgoing=row(2).copy(kind=SystemCallKind.OUTGOING)
        val missed=row(3).copy(kind=SystemCallKind.MISSED)
        val entries=listOf(incoming,outgoing,missed)
        assertEquals(entries,SystemCallHistory.filter(entries,""))
        assertEquals(listOf(outgoing),SystemCallHistory.filter(entries,"+7 (999)",SystemCallKind.OUTGOING))
        assertTrue(SystemCallHistory.filter(entries,"12345678",SystemCallKind.OUTGOING).isEmpty())
    }
    @Test fun privateFilterDoesNotExposeHiddenNumber(){
        val hidden=row(2,number=null)
        val entries=listOf(row(),hidden)
        assertEquals(listOf(hidden),SystemCallHistory.filter(entries,"",privateOnly=true))
        assertTrue(SystemCallHistory.filter(entries,"999",privateOnly=true).isEmpty())
        assertTrue(SystemCallHistory.filter(entries,"",SystemCallKind.MISSED,true).isEmpty())
    }
    @Test fun scanDuplicatesRetainFirstAndReusedIdOnOtherDate(){
        val a=row()
        val b=row(date=200)
        assertEquals(listOf(a,b),SystemCallHistory.uniqueScan(listOf(a,a.copy(durationSec=99),b,b)))
        assertTrue(SystemCallHistory.uniqueScan(emptyList()).isEmpty())
        assertThrows(IllegalArgumentException::class.java){
            SystemCallHistory.uniqueScan(List(SystemCallHistory.MAX_SCAN+1){row(it.toLong())})
        }
    }
    @Test fun selectedPreviewImportKeepsUnselectedOutOfLedger(){
        val selected=SystemCallHistory.filter(listOf(row(),row(2).copy(kind=SystemCallKind.MISSED)),"",SystemCallKind.MISSED)
        val result=SystemCallHistory.merge(emptyList(),selected)
        assertEquals(listOf(row(2).copy(kind=SystemCallKind.MISSED)),result.entries)
        assertEquals(1,result.added)
    }
    @Test fun scanBoundEnforced(){
        assertThrows(IllegalArgumentException::class.java){
            SystemCallHistory.merge(emptyList(),List(SystemCallHistory.MAX_SCAN+1){row(it.toLong())})
        }
    }
}
