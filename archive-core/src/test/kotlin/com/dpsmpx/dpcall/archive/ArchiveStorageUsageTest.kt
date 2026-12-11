// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveStorageUsageTest{
    @get:Rule val folder=TemporaryFolder()
    @Test fun thresholdsUseExactMiBBoundaries(){
        val t=ArchiveStorageThresholds(256,128)
        val m=ArchiveStorageThresholds.MIB
        assertFalse(t.evaluate(ArchiveStorageUsage(256*m-1,128*m+1)).any)
        val w=t.evaluate(ArchiveStorageUsage(256*m,128*m))
        assertTrue(w.archiveHigh);assertTrue(w.freeLow)
    }
    @Test fun disabledThresholdsAndInvalidPreferences(){
        assertFalse(ArchiveStorageThresholds(0,0).evaluate(ArchiveStorageUsage(Long.MAX_VALUE,0)).any)
        assertEquals(ArchiveStorageThresholds(),ArchiveStorageThresholds.fromStored(-1,17))
        assertThrows(IllegalArgumentException::class.java){ArchiveStorageThresholds(1,1)}
    }
    @Test fun nestedRegularFilesCountedOnce(){
        val root=folder.newFolder().toPath()
        val nested=Files.createDirectories(root.resolve(".p2p-recordings").resolve("pending"))
        Files.write(root.resolve("meta"),ByteArray(12))
        Files.write(nested.resolve("pcm"),ByteArray(123))
        val usage=ArchiveStorageScanner.scan(root,{})
        assertEquals(135L,usage.archiveBytes);assertTrue(usage.freeBytes>=0)
    }
    @Test fun symlinksNotTraversed(){
        val root=folder.newFolder().toPath()
        val other=folder.newFolder().toPath()
        Files.write(other.resolve("private"),ByteArray(100))
        Files.createSymbolicLink(root.resolve("link"),other)
        Files.createSymbolicLink(root.resolve("file-link"),other.resolve("private"))
        assertEquals(0L,ArchiveStorageScanner.scan(root,{}).archiveBytes)
    }
    @Test fun scanBoundAndCancellationAreExplicit(){
        val root=folder.newFolder().toPath()
        Files.write(root.resolve("file"),ByteArray(1))
        assertThrows(java.io.IOException::class.java){ArchiveStorageScanner.scan(root,{},1)}
        assertThrows(java.util.concurrent.CancellationException::class.java){
            ArchiveStorageScanner.scan(root,{throw java.util.concurrent.CancellationException()})
        }
    }
    @Test fun authorizedScanRejectsLockedArchive(){
        val key=javax.crypto.KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val policy=ArchiveSessionPolicy({0L})
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),policy)
        assertThrows(SecurityException::class.java){a.storageUsage()}
        policy.authenticated();assertEquals(0L,a.storageUsage().archiveBytes)
        policy.revoke();assertThrows(SecurityException::class.java){a.storageUsage()}
    }
}
