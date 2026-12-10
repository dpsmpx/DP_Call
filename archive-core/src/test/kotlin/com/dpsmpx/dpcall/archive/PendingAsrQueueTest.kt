// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PendingAsrQueueTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = AsrModel("fixture","1","test","test-only","0".repeat(64),1)
    private fun open(root: java.nio.file.Path,key: javax.crypto.SecretKey) =
        AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply { authenticated() })
    private fun fixture(): Triple<AuthorizedArchive,List<UUID>,Pair<java.nio.file.Path,javax.crypto.SecretKey>> {
        val root = folder.newFolder().toPath()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val a = open(root,key)
        val ids = (1..3).map { i -> (a.import(AudioSource("$i.mp3") { ByteArrayInputStream(byteArrayOf(i.toByte())) }) as ImportResult.Added).recording.id }
        return Triple(a,ids,root to key)
    }
    private fun engine(onCall: ()->Unit = {}) = object : LocalAsrEngine {
        override val model = this@PendingAsrQueueTest.model
        override fun close() {}
        override fun transcribe(audio: SeekableAudio,cancelled: ()->Boolean,onSegment: (TranscriptSegment)->Unit): LocalTranscript {
            onCall()
            return LocalTranscript(model,listOf(TranscriptSegment(1,2,"тест")))
        }
    }
    @Test fun persistsEncryptedAcrossSessions() {
        val (a,ids,storage) = fixture()
        val q = PendingAsrQueue(model.sha256,ids,1)
        a.saveAsrQueue(q)
        val bytes = Files.readAllBytes(storage.first.resolve("asr-queue.enc"))
        assertFalse(String(bytes,Charsets.UTF_8).contains(model.sha256))
        a.revoke()
        assertThrows(SecurityException::class.java) { a.pendingAsrQueue() }
        val reopened = open(storage.first,storage.second)
        assertEquals(q,reopened.pendingAsrQueue())
        reopened.clearAsrQueue()
        assertNull(reopened.pendingAsrQueue())
        assertEquals(3,reopened.list().size)
    }
    @Test fun cancelAndResumePreservesAlreadyProcessed() {
        val (a,ids,storage) = fixture()
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        var cancel = false
        assertThrows(CancellationException::class.java) {
            ResumableAsrRunner(a).run(engine(),{cancel},progress = { if (it.completed == 1) cancel = true })
        }
        assertEquals(1,a.pendingAsrQueue()!!.completed)
        assertNotNull(a.transcript(ids[0]))
        assertNull(a.transcript(ids[1]))
        val reopened = open(storage.first,storage.second)
        var calls = 0
        ResumableAsrRunner(reopened).run(engine { calls++ })
        assertEquals(2,calls)
        assertNull(reopened.pendingAsrQueue())
        ids.forEach { assertNotNull(reopened.transcript(it)) }
    }
    @Test fun existingTranscriptNotOverwritten() {
        val (a,ids,_) = fixture()
        val old = LocalTranscript(model,listOf(TranscriptSegment(0,5,"сохранить")))
        a.saveTranscript(ids.first(),old)
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        var calls = 0
        ResumableAsrRunner(a).run(engine { calls++ })
        assertEquals(2,calls)
        assertEquals(old,a.transcript(ids.first()))
    }
    @Test fun invalidQueueAndTamperRejected() {
        val (a,ids,storage) = fixture()
        assertThrows(IllegalArgumentException::class.java) { PendingAsrQueue(model.sha256,listOf(ids.first(),ids.first())) }
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        val file = storage.first.resolve("asr-queue.enc")
        val bytes = Files.readAllBytes(file)
        bytes[30] = (bytes[30].toInt() xor 1).toByte()
        Files.write(file,bytes)
        assertThrows(Exception::class.java) { a.pendingAsrQueue() }
    }
}
