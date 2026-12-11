// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PendingRecordingsTest {
    @get:Rule val folder=TemporaryFolder()
    private fun key()=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val frame=PcmFrame(PcmDirection.LOCAL,0,16000,1,160,320)
    private val pcm=ByteArray(320){42}
    @Test fun requiresForegroundAuthenticationAndConsent(){
        val policy=ArchiveSessionPolicy({0L})
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),policy)
        assertThrows(SecurityException::class.java){a.prepareRecording({true},{0L})}
        policy.authenticated()
        assertThrows(SecurityException::class.java){a.prepareRecording({false},{0L})}
        assertTrue(a.pendingRecordingIds().isEmpty())
    }
    @Test fun scopedWriterSurvivesArchiveLockButReadDoesNot(){
        val policy=ArchiveSessionPolicy({0L})
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),policy)
        policy.authenticated()
        val id=a.prepareRecording({true},{0L}).use{
            policy.revoke()
            it.append(frame,pcm);it.finish(0)
        }
        assertThrows(SecurityException::class.java){a.pendingRecordingIds()}
        assertThrows(SecurityException::class.java){a.importPendingRecording(id,PcmDirection.LOCAL)}
        policy.authenticated()
        assertEquals(listOf(id),a.pendingRecordingIds())
        assertTrue(a.importPendingRecording(id,PcmDirection.LOCAL).second is ImportResult.Added)
        assertTrue(a.importPendingRecording(id,PcmDirection.LOCAL).second is ImportResult.Duplicate)
        assertEquals(listOf(id),a.pendingRecordingIds())
    }
    @Test fun consentLossFailsClosed(){
        val root=folder.newFolder().toPath()
        val p=PendingRecordings(root,key());var allowed=true
        p.prepare({}, {allowed},{0L}).use{
            it.append(frame,pcm);allowed=false
            assertThrows(SecurityException::class.java){it.append(frame,pcm)}
        }
        assertTrue(p.ids{}.isEmpty());assertEquals(0,p.interruptedCount{})
    }
    @Test fun stopAndDurationGatesRejectAdditionalAudio(){
        val p=PendingRecordings(folder.newFolder().toPath(),key())
        var now=0L
        p.prepare({}, {true},{now},1000).use{
            it.append(frame,pcm);it.stopAccepting()
            assertThrows(SecurityException::class.java){it.append(frame,pcm)}
        }
        p.prepare({}, {true},{now},1000).use{
            now=1000
            assertThrows(SecurityException::class.java){it.append(frame,pcm)}
        }
        assertTrue(p.ids{}.isEmpty())
    }
    @Test fun limitedGraceAllowsNormalStopAtDurationLimit(){
        val p=PendingRecordings(folder.newFolder().toPath(),key());var now=0L
        val id=p.prepare({}, {true},{now},1000).use{
            it.append(frame,pcm);now=1000;it.finish(1)
        }
        assertEquals(listOf(id),p.ids{})
        p.prepare({}, {true},{now},1000).use{
            it.append(frame,pcm);now+=31000
            assertThrows(SecurityException::class.java){it.finish(0)}
        }
        assertEquals(listOf(id),p.ids{})
    }
    @Test fun swappedKeyEnvelopeAndWrongArchiveKeyRejected(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key())
        fun record()=p.prepare({}, {true},{0L}).use{it.append(frame,pcm);it.finish(0)}
        val a=record();val b=record()
        assertThrows(Exception::class.java){PendingRecordings(root,key()).source(a,PcmDirection.LOCAL){}}
        Files.copy(root.resolve(a.toString()).resolve("key.enc"),root.resolve(b.toString()).resolve("key.enc"),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        assertThrows(Exception::class.java){p.source(b,PcmDirection.LOCAL){}}
        assertEquals(2,p.ids{}.size)
    }
    @Test fun incompleteDirectoryNeverAppearsAsCompleted(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key())
        p.prepare({}, {true},{0L}).use{
            it.append(frame,pcm)
            assertTrue(p.ids{}.isEmpty());assertEquals(1,p.interruptedCount{})
        }
        assertEquals(0,p.interruptedCount{})
        Files.createDirectory(root.resolve(".recording-interrupted"))
        assertEquals(1,p.interruptedCount{});assertTrue(p.ids{}.isEmpty())
    }
    @Test fun distinctRecordingsHaveDistinctWrappedKeys(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key())
        fun record()=p.prepare({}, {true},{0L}).use{it.append(frame,pcm);it.finish(0)}
        val a=record();val b=record()
        assertNotEquals(a,b)
        assertFalse(Files.readAllBytes(root.resolve(a.toString()).resolve("key.enc")).contentEquals(
            Files.readAllBytes(root.resolve(b.toString()).resolve("key.enc"))))
    }
}
