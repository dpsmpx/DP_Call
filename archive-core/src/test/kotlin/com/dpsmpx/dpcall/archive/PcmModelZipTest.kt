// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmModelZipTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun upsampleMaintainsPhase() {
        val result = ArrayList<Short>()
        val r = PcmResampler(8_000)
        listOf(0,1000,2000).forEach { r.accept(it) { value -> result.add(value) } }
        assertEquals(listOf<Short>(0,500,1000,1500,2000),result)
    }
    @Test fun downsampleAndIdentity() {
        val result = ArrayList<Short>()
        val r = PcmResampler(48_000)
        repeat(7) { r.accept(it*100) { value -> result.add(value) } }
        assertEquals(listOf<Short>(0,300,600),result)
        val identity = ArrayList<Short>()
        val same = PcmResampler(16_000)
        listOf(-32768,0,32767).forEach { same.accept(it) { v -> identity.add(v) } }
        assertEquals(listOf<Short>(-32768,0,32767),identity)
    }
    private fun zip(vararg names: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { z -> for (name in names) { z.putNextEntry(ZipEntry(name)); z.write(byteArrayOf(1,2,3)); z.closeEntry() } }
    }.toByteArray()
    @Test fun modelLayoutExtracts() {
        val root = folder.newFolder().toPath()
        val bytes = zip("ru/am/final.mdl","ru/conf/model.conf","ru/conf/mfcc.conf","ru/graph/HCLG.fst")
        val path = ModelZip.unpack(ByteArrayInputStream(bytes),root,"ru")
        assertTrue(Files.isRegularFile(path.resolve("am/final.mdl")))
    }
    @Test fun traversalAndMissingFilesRejected() {
        val root = folder.newFolder().toPath()
        assertThrows(IOException::class.java) { ModelZip.unpack(ByteArrayInputStream(zip("ru/../escape")) ,root,"ru") }
        assertFalse(Files.exists(root.resolve("escape")))
        assertThrows(IOException::class.java) { ModelZip.unpack(ByteArrayInputStream(zip("ru/am/final.mdl")),folder.newFolder().toPath(),"ru") }
    }
    @Test fun decompressionLimit() {
        assertThrows(IOException::class.java) { ModelZip.unpack(ByteArrayInputStream(zip("ru/am/final.mdl")),folder.newFolder().toPath(),"ru",maxBytes = 2) }
    }
}
