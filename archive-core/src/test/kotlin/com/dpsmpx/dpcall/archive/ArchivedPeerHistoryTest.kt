// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

class ArchivedPeerHistoryTest{
    @get:Rule val folder=TemporaryFolder()
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val event=PeerHistoryEntry("CODE","Алёна",true,PeerHistoryOutcome.ANSWERED,100,1,
        listOf(UUID.randomUUID().toString()),UUID.randomUUID().toString())
    private fun archive(root:java.nio.file.Path)=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
    @Test fun mergeStableIdsAndKeepDistinctEvents(){
        val other=event.copy(eventId=UUID.randomUUID().toString())
        assertEquals(listOf(event,other),ArchivedPeerHistory.merge(listOf(event),listOf(event,other)))
    }
    @Test fun conflictDoesNotOverwrite(){
        assertThrows(IllegalArgumentException::class.java){ArchivedPeerHistory.merge(listOf(event),listOf(event.copy(name="Changed")))}
    }
    @Test fun legacyMultiplicityIsPreserved(){
        val old=event.copy(eventId=null)
        assertEquals(2,ArchivedPeerHistory.merge(listOf(old),listOf(old,old)).size)
        assertEquals(2,ArchivedPeerHistory.merge(listOf(old,old),listOf(old)).size)
    }
    @Test fun boundWithoutSilentEviction(){
        val saved=List(ArchivedPeerHistory.MAX_ENTRIES){event.copy(eventId=UUID.randomUUID().toString())}
        assertThrows(IllegalArgumentException::class.java){ArchivedPeerHistory.merge(saved,listOf(event))}
        assertEquals(ArchivedPeerHistory.MAX_ENTRIES+1,ArchivedPeerHistory.view(saved,listOf(event)).size)
    }
    @Test fun malformedClaimsRejected(){
        for(bad in listOf(event.copy(eventId="bad"),event.copy(journalIds=listOf("bad")),event.copy(startedAtMs=0))){
            assertThrows(IllegalArgumentException::class.java){ArchivedPeerHistory.merge(emptyList(),listOf(bad))}
        }
    }
    @Test fun codecRoundTripAndTrailingBytes(){
        val out=ByteArrayOutputStream();ArchivedPeerHistoryCodec.write(listOf(event),out){}
        assertEquals(listOf(event),ArchivedPeerHistoryCodec.read(ByteArrayInputStream(out.toByteArray())){})
        assertThrows(Exception::class.java){ArchivedPeerHistoryCodec.read(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1))){}}
    }
    @Test fun authenticatedSaveReopenAndRevocation(){
        val root=folder.newFolder().toPath();val a=archive(root)
        assertEquals(listOf(event),a.savePeerHistory(listOf(event)))
        assertEquals(listOf(event),archive(root).peerHistory())
        a.revoke();assertThrows(SecurityException::class.java){a.peerHistory()}
        assertThrows(SecurityException::class.java){a.savePeerHistory(emptyList())}
    }
    @Test fun conflictCancellationAndCorruptionDoNotReplaceLedger(){
        val root=folder.newFolder().toPath();val a=archive(root)
        a.savePeerHistory(listOf(event))
        val file=root.resolve("peer-history.enc");val original=Files.readAllBytes(file)
        assertThrows(IllegalArgumentException::class.java){a.savePeerHistory(listOf(event.copy(name="Other")))}
        assertThrows(CancellationException::class.java){a.savePeerHistory(emptyList()){true}}
        assertArrayEquals(original,Files.readAllBytes(file))
        val damaged=original.copyOf();damaged[damaged.lastIndex]=(damaged.last().toInt() xor 1).toByte();Files.write(file,damaged)
        assertThrows(Exception::class.java){a.savePeerHistory(listOf(event))}
        assertArrayEquals(damaged,Files.readAllBytes(file))
    }
    @Test fun backupRoundTripKeepsJournalAndRecordingAssociation(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val id=a.prepareRecording({true},{0L}).use{
            it.append(PcmFrame(PcmDirection.LOCAL,0,16000,1,160,320),ByteArray(320){42});it.finish(0)
        }
        val saved=event.copy(journalIds=listOf(id.toString()))
        a.savePeerHistory(listOf(saved))
        val record=(a.importPendingRecording(id,PcmDirection.LOCAL).second as ImportResult.Added).recording
        val password="backup-fixture-password".toCharArray()
        val bytes=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
        val parent=folder.newFolder().toPath()
        val staged=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,parent)
        try{
            ArchiveBackup.validateStaged(staged,password)
            val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
            val restored=try{AuthorizedArchive(EncryptedArchiveStore(staged.directory,SecretKeySpec(raw,"AES")),ArchiveSessionPolicy({0L}).apply{authenticated()})}finally{raw.fill(0)}
            assertEquals(listOf(saved),restored.peerHistory())
            assertEquals(listOf(record),PeerRecordingIndex(restored.peerHistory(),restored.list()).recordings(saved))
            restored.revoke()
        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
    }
    @Test fun deepValidationRejectsCorruptPeerHistory(){
        val root=folder.newFolder().toPath();val a=archive(root)
        a.savePeerHistory(listOf(event))
        val file=root.resolve("peer-history.enc")
        val bytes=Files.readAllBytes(file);bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte();Files.write(file,bytes)
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,key)}
    }
}
