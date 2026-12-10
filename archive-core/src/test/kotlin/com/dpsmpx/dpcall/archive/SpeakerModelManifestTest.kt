// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SpeakerModelManifestTest {
    @get:Rule val folder=TemporaryFolder()
    @Test fun manifestRequiresExactDigestAndLength() {
        val spec=SpeakerModelManifest.parse("a".repeat(64)+" 13869103")
        assertEquals(13869103L,spec.bytes)
        assertEquals(SpeakerModelManifest.ID,spec.id)
        for(s in listOf("unverified","a".repeat(64)+" 0","a".repeat(64)+" 999999999","G".repeat(64)+" 1"))
            assertThrows(IllegalArgumentException::class.java){SpeakerModelManifest.parse(s)}
    }
    @Test fun auditedManifestIsRepresentable() {
        val spec=SpeakerModelManifest.parse("a74d8f51144484813e16af689bb0f916b7a111e2347f467c4933c1166097b5a7 13869103\n")
        assertEquals(13869103L,spec.bytes)
        assertEquals(SpeakerModelManifest.ID,spec.id)
    }
    private fun zip(names:List<String>):ByteArray {
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use{out->names.forEach{out.putNextEntry(ZipEntry(it));out.write(byteArrayOf(1));out.closeEntry()}}
        return bytes.toByteArray()
    }
    private val names=listOf("mfcc.conf","final.ext.raw","mean.vec","transform.mat").map{SpeakerModelManifest.ID+"/"+it}
    @Test fun exactSpeakerLayout() {
        val path=ModelZip.unpackSpeaker(ByteArrayInputStream(zip(names)),folder.newFolder().toPath())
        assertTrue(Files.isRegularFile(path.resolve("final.ext.raw")))
    }
    @Test fun missingRequiredWeightsRejected() {
        assertThrows(java.io.IOException::class.java){ModelZip.unpackSpeaker(ByteArrayInputStream(zip(names.dropLast(1))),folder.newFolder().toPath())}
    }
    @Test fun traversalRejected() {
        assertThrows(java.io.IOException::class.java){ModelZip.unpackSpeaker(ByteArrayInputStream(zip(names+("vosk-model-spk-0.4/../evil"))),folder.newFolder().toPath())}
    }
}
