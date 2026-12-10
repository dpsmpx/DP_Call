// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = AsrModel("fixture","1","test","test-only",
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",3)
    private fun fixture(): Triple<AuthorizedArchive,UUID,java.nio.file.Path> {
        val root = folder.newFolder().toPath()
        val store = EncryptedArchiveStore(root,KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val archive = AuthorizedArchive(store,ArchiveSessionPolicy({0L}).apply { authenticated() })
        val id = (archive.import(AudioSource("test.mp3") { ByteArrayInputStream(byteArrayOf(1,2,3)) }) as ImportResult.Added).recording.id
        return Triple(archive,id,root)
    }
    private val transcript = LocalTranscript(model,listOf(
        TranscriptSegment(100,300,"Алёна обещала перезвонить","A"),
        TranscriptSegment(400,900,"Завтра отправить отчёт","B"),
        TranscriptSegment(1000,1200,"Отчёт готов завтра",null)
    ))

    @Test fun encryptedTranscriptRoundTrip() {
        val (a,id,root) = fixture()
        assertNull(a.transcript(id))
        a.saveTranscript(id,transcript)
        assertEquals(transcript,a.transcript(id))
        val bytes = Files.readAllBytes(root.resolve(id.toString()).resolve("transcript.enc"))
        assertFalse(String(bytes,Charsets.UTF_8).contains("Алёна"))
        a.revoke()
        assertThrows(SecurityException::class.java) { a.transcript(id) }
        assertThrows(SecurityException::class.java) { a.saveTranscript(id,transcript) }
    }
    @Test fun tamperedTranscriptFails() {
        val (a,id,root) = fixture()
        a.saveTranscript(id,transcript)
        val file = root.resolve(id.toString()).resolve("transcript.enc")
        val bytes = Files.readAllBytes(file)
        bytes[30] = (bytes[30].toInt() xor 1).toByte()
        Files.write(file,bytes)
        assertThrows(Exception::class.java) { a.transcript(id) }
    }
    @Test fun replaceTranscript() {
        val (a,id,_) = fixture()
        a.saveTranscript(id,transcript)
        val replacement = transcript.copy(segments = emptyList())
        a.saveTranscript(id,replacement)
        assertEquals(replacement,a.transcript(id))
    }
    @Test fun indexRussianWordsAndTimestamps() {
        val (a,id,_) = fixture()
        a.saveTranscript(id,transcript)
        val index = a.buildTranscriptIndex()
        assertEquals(100L,index.search("АЛЕНА").single().startMs)
        assertEquals(id,index.search("перезвонить").single().recordingId)
        assertEquals(2,index.search("завтра отчет").size)
        assertEquals(1000L,index.search("готов завтра").first().startMs)
        assertTrue(index.search("ал").isEmpty())
        a.revoke()
        assertThrows(SecurityException::class.java) { index.search("отчёт") }
        index.close()
    }
    @Test fun shelfInstallsAndVerifies() {
        val shelf = LocalModelShelf(folder.newFolder().toPath(),0)
        val path = shelf.install(model,{ ByteArrayInputStream("abc".toByteArray()) })
        assertTrue(shelf.verified(model))
        assertEquals(path,shelf.install(model,{ error("Already installed") }))
        Files.write(path,"abd".toByteArray())
        assertFalse(shelf.verified(model))
        assertTrue(shelf.remove(model))
    }
    @Test fun shelfRejectsWrongOrCancelled() {
        val root = folder.newFolder().toPath()
        val shelf = LocalModelShelf(root,0)
        assertThrows(IOException::class.java) { shelf.install(model,{ ByteArrayInputStream("abd".toByteArray()) }) }
        assertThrows(CancellationException::class.java) { shelf.install(model,{ ByteArrayInputStream("abc".toByteArray()) },{true}) }
        assertFalse(shelf.verified(model))
        Files.newDirectoryStream(root).use { assertFalse(it.iterator().hasNext()) }
    }
    @Test fun runnerCommitsAndPreservesPreviousOnCancel() {
        val (a,id,_) = fixture()
        val engine = object : LocalAsrEngine {
            override val model = this@TranscriptModelTest.model
            override fun close() {}
            override fun transcribe(audio: SeekableAudio, cancelled: () -> Boolean, onSegment: (TranscriptSegment)->Unit): LocalTranscript {
                assertEquals(3L,audio.size)
                transcript.segments.forEach(onSegment)
                return transcript
            }
        }
        val progress = mutableListOf<Int>()
        TranscriptionRunner(a).run(listOf(id,id),engine,progress = { progress.add(it.completed) })
        assertEquals(listOf(0,0,1),progress)
        assertEquals(transcript,a.transcript(id))
        var stop = false
        assertThrows(CancellationException::class.java) {
            TranscriptionRunner(a).run(listOf(id),engine,{stop},onSegment = { _,_ -> stop = true })
        }
        assertEquals(transcript,a.transcript(id))
    }
}
