// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveCoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun source(name: String, data: ByteArray) = AudioSource(name) { ByteArrayInputStream(data) }
    private fun added(result: ImportResult) = (result as ImportResult.Added).recording

    @Test fun importAndRoundTripAcrossChunks() {
        val root = folder.newFolder().toPath()
        val k = key()
        val bytes = ByteArray(150_000) { (it % 251).toByte() }
        val record = added(EncryptedArchiveStore(root, k) { 123L }.import(source("call.MP3", bytes)))
        val reopened = EncryptedArchiveStore(root, k)
        assertEquals(listOf(record), reopened.list())
        assertEquals(123L, record.importedAtMs)
        assertEquals(bytes.size.toLong(), record.byteCount)
        val out = ByteArrayOutputStream()
        reopened.copyVerified(record.id, out)
        assertArrayEquals(bytes, out.toByteArray())
    }

    @Test fun exactDedupAcrossNamesAndReopen() {
        val root = folder.newFolder().toPath()
        val k = key()
        val bytes = byteArrayOf(1,2,3)
        val first = added(EncryptedArchiveStore(root,k).import(source("one.mp3",bytes)))
        val other = EncryptedArchiveStore(root,k)
        assertEquals(ImportResult.Duplicate(first), other.import(source("two.mp3",bytes)))
        assertEquals(1, other.list().size)
    }

    @Test fun identicalNamesDifferentContentAreNotDeduplicated() {
        val store = EncryptedArchiveStore(folder.newFolder().toPath(),key())
        val a = added(store.import(source("call.mp3",byteArrayOf(1))))
        val b = added(store.import(source("call.mp3",byteArrayOf(2))))
        assertNotEquals(a.id,b.id)
        assertEquals(2,store.list().size)
    }

    @Test fun emptyFileRejectedAndNoVisibleEntry() {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,key())
        assertEquals(ImportResult.Rejected(ImportResult.Reason.EMPTY),store.import(source("empty.mp3",byteArrayOf())))
        assertTrue(store.list().isEmpty())
        assertEquals(0,root.toFile().listFiles()!!.size)
    }

    @Test fun rejectsUnsupportedAndControlCharactersBeforeOpening() {
        val store = EncryptedArchiveStore(folder.newFolder().toPath(),key())
        assertEquals(ImportResult.Rejected(ImportResult.Reason.UNSUPPORTED_FORMAT),
            store.import(AudioSource("file.exe") { error("must not open") }))
        assertEquals(ImportResult.Rejected(ImportResult.Reason.INVALID_NAME),
            store.import(AudioSource("bad\n.mp3") { error("must not open") }))
    }

    @Test fun sourceNameCannotEscapeStoreAndNoPlaintextMetadata() {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,key())
        val name = "../../VERY_PRIVATE_RECORD_NAME.mp3"
        val payload = "PRIVATE_PAYLOAD_0123456789".toByteArray()
        val record = added(store.import(source(name,payload)))
        val dir = root.resolve(record.id.toString())
        assertTrue(Files.isDirectory(dir))
        assertFalse(String(Files.readAllBytes(dir.resolve("meta.enc")), Charsets.ISO_8859_1).contains(name))
        assertFalse(String(Files.readAllBytes(dir.resolve("audio.enc")), Charsets.ISO_8859_1).contains(String(payload)))
        assertEquals(name,store.list().single().displayName)
    }

    @Test fun tamperedAudioFailsAuthentication() {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,key())
        val record = added(store.import(source("call.mp3",ByteArray(100){7})))
        val p = root.resolve(record.id.toString()).resolve("audio.enc")
        val bytes = Files.readAllBytes(p)
        bytes[30] = (bytes[30].toInt() xor 1).toByte()
        Files.write(p,bytes)
        assertThrows(Exception::class.java) { store.copyVerified(record.id,ByteArrayOutputStream()) }
    }

    @Test fun missingFinalMarkerFails() {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,key())
        val record = added(store.import(source("call.mp3",byteArrayOf(1,2,3))))
        val p = root.resolve(record.id.toString()).resolve("audio.enc")
        val bytes = Files.readAllBytes(p)
        Files.write(p,bytes.copyOf(bytes.size-1))
        assertThrows(Exception::class.java) { store.copyVerified(record.id,ByteArrayOutputStream()) }
    }

    @Test fun wrongKeyCannotReadCatalog() {
        val root = folder.newFolder().toPath()
        added(EncryptedArchiveStore(root,key()).import(source("call.mp3",byteArrayOf(1))))
        assertThrows(Exception::class.java) { EncryptedArchiveStore(root,key()).list() }
    }

    @Test fun sourceFailureRollsBackStaging() {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,key())
        assertThrows(IOException::class.java) {
            store.import(AudioSource("call.mp3") { object : InputStream() {
                override fun read(): Int = throw IOException("synthetic read failure")
            } })
        }
        assertTrue(store.list().isEmpty())
        assertEquals(0,root.toFile().listFiles()!!.size)
    }

    @Test fun interruptedStagingRecovery() {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,key())
        val staged = Files.createTempDirectory(root,".stage-")
        Files.write(staged.resolve("audio.enc"),byteArrayOf(1))
        val record = added(store.import(source("call.mp3",byteArrayOf(2))))
        assertEquals(1,store.discardInterruptedImports())
        assertEquals(listOf(record),store.list())
    }

    @Test fun sessionStartsLockedExpiresAfterFifteenMinutesAndRevokes() {
        var time = 0L
        val session = ArchiveSessionPolicy({time})
        assertFalse(session.isAuthorized())
        session.authenticated()
        time = 899_999
        assertTrue(session.isAuthorized())
        time = 900_000
        assertFalse(session.isAuthorized())
        session.authenticated()
        assertTrue(session.touch())
        session.revoke()
        assertFalse(session.isAuthorized())
    }

    @Test fun activityExtendsSessionAndClockRollbackRevokes() {
        var time = 100L
        val session = ArchiveSessionPolicy({time},1000)
        session.authenticated()
        time = 900
        assertTrue(session.touch())
        time = 1500
        assertTrue(session.isAuthorized())
        time = 800
        assertFalse(session.isAuthorized())
    }
}
