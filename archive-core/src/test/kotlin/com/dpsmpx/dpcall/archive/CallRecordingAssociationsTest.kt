// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CallRecordingAssociationsTest{
    @get:Rule val folder=TemporaryFolder()
    private val call=SystemCallEntry(7,1000,30,SystemCallKind.OUTGOING,"+79991234567")
    private val key=SystemCallHistory.key(call)
    private val record=UUID.fromString("123e4567-e89b-42d3-a456-426614174000")
    @Test fun onlyExplicitKnownCallAndRecordingCanBeLinked(){
        val row=CallRecordingAssociations.add(emptyList(),listOf(call),setOf(record),key,record,2000)
        assertEquals(CallRecordingAssociation(key,record,2000),row.single())
        assertEquals(row,CallRecordingAssociations.forCall(row,key))
    }
    @Test fun unknownCallOrRecordingRejected(){
        assertThrows(IllegalArgumentException::class.java){
            CallRecordingAssociations.add(emptyList(),emptyList(),setOf(record),key,record,2000)
        }
        assertThrows(IllegalArgumentException::class.java){
            CallRecordingAssociations.add(emptyList(),listOf(call),emptySet(),key,record,2000)
        }
    }
    @Test fun recordingCannotBeSilentlyReassigned(){
        val other=SystemCallKey(8,2000)
        val row=CallRecordingAssociation(key,record,2000)
        assertThrows(IllegalArgumentException::class.java){
            CallRecordingAssociations.add(listOf(row),listOf(call,call.copy(providerId=8,startedAtMs=2000)),setOf(record),other,record,3000)
        }
    }
    @Test fun exactUnlinkOnly(){
        val row=CallRecordingAssociation(key,record,2000)
        assertTrue(CallRecordingAssociations.remove(listOf(row),key,record).isEmpty())
        assertThrows(IllegalArgumentException::class.java){CallRecordingAssociations.remove(listOf(row),key,UUID.randomUUID())}
    }
    @Test fun codecRoundTripAndTrailingBytesRejected(){
        val rows=listOf(CallRecordingAssociation(key,record,2000))
        val out=ByteArrayOutputStream();CallRecordingAssociationCodec.write(rows,out){}
        assertEquals(rows,CallRecordingAssociationCodec.read(ByteArrayInputStream(out.toByteArray())){})
        val bad=out.toByteArray()+byteArrayOf(1)
        assertThrows(java.io.IOException::class.java){CallRecordingAssociationCodec.read(ByteArrayInputStream(bad)){}}
    }
    @Test fun encryptedStorePersistsOnlyAuthenticatedLinks(){
        val root=folder.newFolder().toPath()
        val aes=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val store=EncryptedArchiveStore(root,aes){2000L}
        val imported=store.import(AudioSource("call.mp3",open={ByteArrayInputStream(byteArrayOf(1,2,3))})) as ImportResult.Added
        store.importSystemHistory(listOf(call)){}
        val saved=store.linkSystemCallRecording(key,imported.recording.id,2000){}
        assertEquals(1,saved.size)
        val encrypted=Files.readAllBytes(root.resolve("system-call-links.enc"))
        assertFalse(String(encrypted,Charsets.ISO_8859_1).contains(imported.recording.id.toString()))
        assertEquals(saved,EncryptedArchiveStore(root,aes).systemCallLinks{})
    }
    @Test fun unlinkIsDurable(){
        val root=folder.newFolder().toPath()
        val aes=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val store=EncryptedArchiveStore(root,aes)
        val imported=store.import(AudioSource("call.mp3",open={ByteArrayInputStream(byteArrayOf(1))})) as ImportResult.Added
        store.importSystemHistory(listOf(call)){}
        store.linkSystemCallRecording(key,imported.recording.id,2000){}
        assertTrue(store.unlinkSystemCallRecording(key,imported.recording.id){}.isEmpty())
        assertTrue(EncryptedArchiveStore(root,aes).systemCallLinks{}.isEmpty())
    }
    @Test fun cancellationDoesNotPublishAssociation(){
        val root=folder.newFolder().toPath()
        val aes=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val store=EncryptedArchiveStore(root,aes)
        val imported=store.import(AudioSource("call.mp3",open={ByteArrayInputStream(byteArrayOf(1))})) as ImportResult.Added
        store.importSystemHistory(listOf(call)){}
        assertThrows(java.util.concurrent.CancellationException::class.java){
            store.linkSystemCallRecording(key,imported.recording.id,2000){throw java.util.concurrent.CancellationException()}
        }
        assertTrue(EncryptedArchiveStore(root,aes).systemCallLinks{}.isEmpty())
    }
}
