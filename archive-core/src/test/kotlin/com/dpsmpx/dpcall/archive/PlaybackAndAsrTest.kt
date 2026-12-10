// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaybackAndAsrTest {
    @get:Rule val folder = TemporaryFolder()
    private fun fixture(): Triple<AuthorizedArchive, ArchiveRecording, java.nio.file.Path> {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val policy = ArchiveSessionPolicy({0L}).apply { authenticated() }
        val archive = AuthorizedArchive(store,policy)
        val record = (archive.import(AudioSource("synthetic.mp3") { ByteArrayInputStream(data) }) as ImportResult.Added).recording
        return Triple(archive,record,root.resolve(record.id.toString()).resolve("audio.enc"))
    }
    private val data = ByteArray(150_000) { (it % 251).toByte() }

    @Test fun randomSeekAndShortReadAcrossChunk() {
        val (a,r,_) = fixture()
        a.openAudio(r.id).use {
            assertEquals(data.size.toLong(),it.size)
            val dst = ByteArray(20)
            assertEquals(6,it.readAt(65_530,dst,2,18))
            assertArrayEquals(data.copyOfRange(65_530,65_536),dst.copyOfRange(2,8))
            assertEquals(20,it.readAt(90_000,dst,0,20))
            assertArrayEquals(data.copyOfRange(90_000,90_020),dst)
            assertEquals(-1,it.readAt(data.size.toLong(),dst,0,20))
            assertEquals(0,it.readAt(data.size.toLong(),dst,0,0))
        }
    }

    @Test fun revokedReaderCannotReturnCachedData() {
        val (a,r,_) = fixture()
        a.openAudio(r.id).use {
            assertEquals(1,it.readAt(0,ByteArray(1),0,1))
            a.revoke()
            assertThrows(SecurityException::class.java) { it.readAt(1,ByteArray(1),0,1) }
        }
        assertThrows(SecurityException::class.java) { a.openAudio(r.id) }
    }

    @Test fun tamperedChunkFailsOnRead() {
        val (a,r,p) = fixture()
        val bytes = Files.readAllBytes(p)
        bytes[30] = (bytes[30].toInt() xor 1).toByte()
        Files.write(p,bytes)
        a.openAudio(r.id).use {
            assertThrows(Exception::class.java) { it.readAt(0,ByteArray(10),0,10) }
        }
    }

    @Test fun truncatedFinalMarkerFailsOnOpen() {
        val (a,r,p) = fixture()
        val bytes = Files.readAllBytes(p)
        Files.write(p,bytes.copyOf(bytes.size-1))
        assertThrows(Exception::class.java) { a.openAudio(r.id) }
    }

    @Test fun modelIntegrityExactSizeAndHash() {
        val model = AsrModel("test","1","fixture","test-only",
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",3)
        assertTrue(ModelIntegrity.verify(ByteArrayInputStream("abc".toByteArray()),model))
        assertFalse(ModelIntegrity.verify(ByteArrayInputStream("abd".toByteArray()),model))
        assertFalse(ModelIntegrity.verify(ByteArrayInputStream("abcd".toByteArray()),model))
        assertFalse(ModelIntegrity.verify(ByteArrayInputStream("ab".toByteArray()),model))
    }

    @Test fun transcriptValidation() {
        assertThrows(IllegalArgumentException::class.java) { TranscriptSegment(10,9,"invalid") }
        val model = AsrModel("test","1","fixture","test-only","0".repeat(64),1)
        assertThrows(IllegalArgumentException::class.java) {
            LocalTranscript(model,listOf(TranscriptSegment(10,20,"два"),TranscriptSegment(0,5,"один")))
        }
    }
}
