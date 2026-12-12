// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class PeerHistoryRetentionTest{
    @get:Rule val folder=TemporaryFolder()
    private val now=400L*86_400_000L
    private val event=PeerHistoryEntry("CODE","Name",true,PeerHistoryOutcome.ANSWERED,now,1,eventId=UUID.randomUUID().toString())
    private fun older(days:Int)=event.copy(startedAtMs=now-days*86_400_000L,eventId=UUID.randomUUID().toString())
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun archive(root:java.nio.file.Path)=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
    @Test fun ageBoundaryIsStrict(){
        assertEquals(setOf(2),PeerHistoryRetention.olderThan(listOf(older(29),older(30),older(31)),30,now))
    }
    @Test fun retentionOptionsAndFutureRows(){
        val rows=listOf(older(91),older(366),older(-1))
        assertEquals(setOf(0,1),PeerHistoryRetention.olderThan(rows,90,now))
        assertEquals(setOf(1),PeerHistoryRetention.olderThan(rows,365,now))
        assertThrows(IllegalArgumentException::class.java){PeerHistoryRetention.olderThan(rows,7,now)}
    }
    @Test fun exactSelectionAndLegacyMultiplicity(){
        val legacy=event.copy(eventId=null)
        val rows=listOf(event,legacy,legacy)
        assertEquals(listOf(event,legacy),PeerHistoryRetention.remove(rows,rows,setOf(1)))
    }
    @Test fun staleSnapshotRejected(){
        val rows=listOf(event,older(1))
        assertThrows(IllegalArgumentException::class.java){PeerHistoryRetention.remove(rows.reversed(),rows,setOf(0))}
    }
    @Test fun invalidSelectionRejected(){
        val rows=listOf(event)
        for(indices in listOf(emptySet(),setOf(-1),setOf(1))){
            assertThrows(IllegalArgumentException::class.java){PeerHistoryRetention.remove(rows,rows,indices)}
        }
    }
    @Test fun removePersistsWithoutChangingAudio(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val record=(a.import(AudioSource("audio.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val rows=a.savePeerHistory(listOf(event,older(1)))
        assertEquals(listOf(rows[1]),a.removePeerHistory(rows,setOf(0)))
        val reopened=archive(root)
        assertEquals(listOf(rows[1]),reopened.peerHistory())
        assertEquals(listOf(record),reopened.list())
    }
    @Test fun staleAndCancellationPreserveCiphertext(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val rows=a.savePeerHistory(listOf(event))
        val file=root.resolve("peer-history.enc");val original=Files.readAllBytes(file)
        assertThrows(IllegalArgumentException::class.java){a.removePeerHistory(emptyList(),setOf(0))}
        assertThrows(CancellationException::class.java){a.removePeerHistory(rows,setOf(0)){true}}
        assertArrayEquals(original,Files.readAllBytes(file))
    }
    @Test fun removalRequiresAuthorization(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val rows=a.savePeerHistory(listOf(event));a.revoke()
        assertThrows(SecurityException::class.java){a.removePeerHistory(rows,setOf(0))}
        assertEquals(rows,archive(root).peerHistory())
    }
    @Test fun allRemovedLedgerRemainsReadable(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val rows=a.savePeerHistory(listOf(event))
        assertTrue(a.removePeerHistory(rows,setOf(0)).isEmpty())
        assertTrue(archive(root).peerHistory().isEmpty())
    }
    @Test fun recentJournalRemainsIndependent(){
        val rows=listOf(event)
        val protected=PeerHistoryRetention.remove(rows,rows,setOf(0))
        assertEquals(rows,ArchivedPeerHistory.view(protected,rows))
        assertEquals(rows,ArchivedPeerHistory.merge(protected,rows))
    }
}
