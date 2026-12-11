// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BatchCatalogTest {
    @get:Rule val folder = TemporaryFolder()
    private fun source(name: String, data: Int) = AudioSource(name) { ByteArrayInputStream(byteArrayOf(data.toByte())) }
    private fun store() = EncryptedArchiveStore(folder.newFolder().toPath(), KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())

    @Test fun batchCountsAndResumeDeduplicates() {
        val store = store()
        val sources = listOf(source("a.mp3",1),source("b.mp3",1),source("c.mp3",2),source("bad.txt",3))
        val progress = mutableListOf<BatchProgress>()
        val first = BatchImport.run(sources,store::import,progress = { progress.add(it) })
        assertEquals(BatchProgress(4,2,1,1,0),first)
        assertEquals(listOf(0,1,2,3,4), progress.map { it.processed })
        assertEquals(BatchProgress(4,0,3,1,0),BatchImport.run(sources,store::import))
        assertEquals(2,store.list().size)
    }

    @Test fun cancelRetainsCompletedFiles() {
        val store = store()
        var stop = false
        val sources = listOf(source("a.mp3",1),source("b.mp3",2))
        assertThrows(CancellationException::class.java) {
            BatchImport.run(sources,store::import,{stop}) { if (it.processed == 1) stop = true }
        }
        assertEquals(1,store.list().size)
        assertEquals(BatchProgress(2,1,1),BatchImport.run(sources,store::import))
    }

    @Test fun cancellationDuringReadLeavesNoEntry() {
        val store = store()
        var checks = 0
        assertThrows(CancellationException::class.java) {
            BatchImport.run(listOf(source("a.mp3",1)),store::import,{ ++checks >= 2 })
        }
        assertTrue(store.list().isEmpty())
    }

    @Test fun indexIncludesNewRecords() {
        val store = store()
        assertTrue(store.list().isEmpty())
        repeat(30) { store.import(source("a$it.mp3",it)) }
        assertEquals(30,store.list().size)
        assertTrue(store.import(source("duplicate.mp3",17)) is ImportResult.Duplicate)
    }

    @Test fun russianFilenameFilter() {
        fun row(name: String) = ArchiveRecording(UUID.randomUUID(),name,1,"hash",0,null)
        val a = row("Алёна Работа.MP3")
        val b = row("Другой звонок.mp3")
        assertEquals(listOf(a),ArchiveCatalog.filter(listOf(a,b),"алена РАБОТА"))
        assertEquals(listOf(a,b),ArchiveCatalog.filter(listOf(a,b),"  "))
        assertTrue(ArchiveCatalog.filter(listOf(a,b),"не найдено").isEmpty())
    }
}
