// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PendingRecoveryTest {
    @get:Rule val folder=TemporaryFolder()
    private fun key()=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun record(p:PendingRecordings):UUID=p.prepare({}, {true},{0L}).use{
        it.append(PcmFrame(PcmDirection.LOCAL,0,16000,1,160,320),ByteArray(320){1})
        it.finish(0)
    }
    private fun stage(root:Path,id:UUID):Path=Files.move(root.resolve(id.toString()),root.resolve(".recording-$id"))
    @Test fun fullyAuthenticatedStageRecoveredAndRetryIdempotent(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key());val id=record(p)
        stage(root,id);assertTrue(p.ids{}.isEmpty())
        assertEquals(PendingRecovery(1,0),p.recover{})
        assertEquals(listOf(id),p.ids{})
        assertEquals(1L,p.source(id,PcmDirection.LOCAL){}.first.localFrames)
        assertEquals(PendingRecovery(0,0),p.recover{})
    }
    @Test fun corruptedFinalMarkerRetained(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key());val id=record(p)
        val dir=stage(root,id);val f=dir.resolve("$id.pcm.enc")
        val bytes=Files.readAllBytes(f);Files.write(f,bytes.copyOf(bytes.size-1))
        assertEquals(PendingRecovery(0,1),p.recover{})
        assertTrue(Files.exists(f));assertTrue(p.ids{}.isEmpty())
    }
    @Test fun unfinishedAndUnknownFilesRetained(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key());val id=record(p)
        val dir=stage(root,id);Files.write(dir.resolve("unknown"),byteArrayOf(1))
        Files.createDirectory(root.resolve(".recording-unknown"))
        assertEquals(PendingRecovery(0,2),p.recover{})
        assertTrue(Files.exists(dir.resolve("unknown")))
    }
    @Test fun targetCollisionNeverOverwrites(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key());val id=record(p)
        val dir=stage(root,id);val target=Files.createDirectory(root.resolve(id.toString()))
        Files.write(target.resolve("keep"),byteArrayOf(42))
        assertEquals(PendingRecovery(0,1),p.recover{})
        assertArrayEquals(byteArrayOf(42),Files.readAllBytes(target.resolve("keep")))
        assertTrue(Files.exists(dir))
    }
    @Test fun cancelledRecoveryDoesNotPublish(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key());val id=record(p)
        stage(root,id)
        assertThrows(java.util.concurrent.CancellationException::class.java){
            p.recover{throw java.util.concurrent.CancellationException()}
        }
        assertTrue(p.ids{}.isEmpty());assertEquals(1,p.interruptedCount{})
    }
    @Test fun storageCountsCompletedAndInterruptedSeparately(){
        val root=folder.newFolder().toPath();val p=PendingRecordings(root,key());val id=record(p)
        val before=p.storage{};assertTrue(before.completedBytes>0);assertEquals(0L,before.interruptedBytes)
        stage(root,id)
        val after=p.storage{};assertEquals(0L,after.completedBytes)
        assertEquals(before.completedBytes,after.interruptedBytes);assertTrue(after.freeBytes>=0)
    }
    @Test fun storageAndRecoveryRequireArchiveAuthorization(){
        val policy=ArchiveSessionPolicy({0L})
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),policy)
        assertThrows(SecurityException::class.java){a.pendingStorage()}
        assertThrows(SecurityException::class.java){a.recoverPendingRecordings()}
    }
    @Test fun reserveProbeCachesOnlyPositiveAndForcesFinalCheck(){
        var now=0L;var calls=0;var available=true
        val probe=RecordingStorageProbe({now},{calls++;available})
        assertTrue(probe.check());repeat(100){assertTrue(probe.check())};assertEquals(1,calls)
        now=999;assertTrue(probe.check());assertEquals(1,calls)
        available=false;assertFalse(probe.check(true));assertEquals(2,calls)
        assertFalse(probe.check());assertEquals(3,calls)
        available=true;assertTrue(probe.check());now=1999;assertTrue(probe.check());assertEquals(5,calls)
    }
    @Test fun reserveProbeRechecksOnClockRollback(){
        var now=100L;var calls=0
        val probe=RecordingStorageProbe({now},{calls++;true})
        assertTrue(probe.check());now=99;assertTrue(probe.check());assertEquals(2,calls)
    }
}
