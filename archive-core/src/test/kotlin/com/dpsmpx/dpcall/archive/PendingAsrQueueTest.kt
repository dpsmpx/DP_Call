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
    @Test fun lazyExistingQueueNeverLoadsEngine(){
        val (a,ids,_)=fixture()
        val old=LocalTranscript(model,listOf(TranscriptSegment(0,5,"сохранить")))
        ids.forEach{a.saveTranscript(it,old)}
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        var final:PendingAsrQueue?=null
        ResumableAsrRunner(a).runLazy(model.sha256,{error("must not load")},progress={final=it})
        assertEquals(3,final!!.existing)
        assertEquals(0,final!!.recognized)
        assertNull(a.pendingAsrQueue())
    }
    @Test fun mixedQueueLoadsEngineOnceAndCountsOutcomes(){
        val (a,ids,_)=fixture()
        a.saveTranscript(ids.first(),LocalTranscript(model,emptyList()))
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        var loads=0
        var final:PendingAsrQueue?=null
        ResumableAsrRunner(a).runLazy(model.sha256,{action->loads++;action(engine())},progress={final=it})
        assertEquals(1,loads)
        assertEquals(1,final!!.existing)
        assertEquals(2,final!!.recognized)
    }
    @Test fun modelFailureKeepsAuthenticatedPrefix(){
        val (a,ids,_)=fixture()
        a.saveTranscript(ids.first(),LocalTranscript(model,emptyList()))
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        assertThrows(IllegalStateException::class.java){
            ResumableAsrRunner(a).runLazy(model.sha256,{error("load failed")})
        }
        val q=a.pendingAsrQueue()!!
        assertEquals(1,q.existing)
        assertEquals(ids[1],q.currentId)
    }
    @Test fun finishedCheckpointClearsWithoutEngine(){
        val (a,ids,_)=fixture()
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids,ids.size,skipped=ids.size))
        ResumableAsrRunner(a).runLazy(model.sha256,{error("must not load")})
        assertNull(a.pendingAsrQueue())
    }
    @Test fun staleModelDoesNotAdvance(){
        val (a,ids,_)=fixture()
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        assertThrows(IllegalArgumentException::class.java){
            ResumableAsrRunner(a).runLazy("a".repeat(64),{error("must not load")})
        }
        assertEquals(0,a.pendingAsrQueue()!!.completed)
    }
    @Test fun v1CheckpointReadsAsUnclassified(){
        val id=UUID.randomUUID()
        val buffer=java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(buffer).use{out->
            out.writeInt(1);out.writeUTF(model.sha256);out.writeInt(1);out.writeInt(1)
            out.writeLong(id.mostSignificantBits);out.writeLong(id.leastSignificantBits)
        }
        val q=PendingQueueCodec.read(ByteArrayInputStream(buffer.toByteArray()))
        assertEquals(1,q.unclassified);assertEquals(0,q.recognized)
        assertEquals(0,q.remaining)
    }
    @Test fun outcomeCountersPersistAndRejectInvalidSum(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids).advanceSkipped().advanceRecognized().advanceExisting()
        a.saveAsrQueue(q)
        assertEquals(q,a.pendingAsrQueue())
        assertEquals(0,q.unclassified)
        assertThrows(IllegalArgumentException::class.java){q.copy(recognized=3)}
    }
    @Test fun noOpEngineProviderCannotClearPendingQueue(){
        val (a,ids,_)=fixture()
        a.saveAsrQueue(PendingAsrQueue(model.sha256,ids))
        assertThrows(IllegalStateException::class.java){ResumableAsrRunner(a).runLazy(model.sha256,{})}
        assertEquals(0,a.pendingAsrQueue()!!.completed)
    }
    @Test fun scopedGrantRequiresExactCheckpoint(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        assertThrows(IllegalStateException::class.java){a.authorizeAsrQueue(q.advanceSkipped(),{0L},1000)}
    }
    @Test fun grantExpiresAndCannotBeRenewed(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        var now=100L
        val access=a.authorizeAsrQueue(q,{now},1000)
        access.begin(model.sha256)
        now=1100
        assertFalse(access.isAuthorized())
        now=100
        assertFalse(access.isAuthorized())
        assertThrows(SecurityException::class.java){access.queue()}
    }
    @Test fun grantIsOneUseAndModelBound(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        a.authorizeAsrQueue(q,{0L},1000).use{access->
            assertThrows(IllegalArgumentException::class.java){access.begin("b".repeat(64))}
            access.begin(model.sha256)
            assertThrows(IllegalStateException::class.java){access.begin(model.sha256)}
        }
    }
    @Test fun parentRevokeStopsAlreadyOpenedAudio(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        a.authorizeAsrQueue(q,{0L},1000).use{access->
            access.begin(model.sha256)
            access.openCurrentAudio().use{audio->
                a.revoke()
                assertThrows(SecurityException::class.java){audio.readAt(0,ByteArray(1),0,1)}
            }
        }
    }
    @Test fun changedQueueRejectsWrite(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        a.authorizeAsrQueue(q,{0L},1000).use{access->
            access.begin(model.sha256)
            a.saveAsrQueue(q.advanceSkipped())
            assertThrows(IllegalStateException::class.java){access.saveCurrentTranscript(LocalTranscript(model,emptyList()))}
            assertNull(a.transcript(ids[0]))
        }
    }
    @Test fun cannotAdvanceWithoutAuthenticatedResult(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        a.authorizeAsrQueue(q,{0L},1000).use{access->
            access.begin(model.sha256)
            assertThrows(IllegalStateException::class.java){access.advance(q.advanceRecognized())}
            assertThrows(IllegalArgumentException::class.java){access.advance(q.advanceSkipped())}
            assertThrows(IllegalArgumentException::class.java){access.hasTranscript(UUID.randomUUID())}
            assertThrows(IllegalStateException::class.java){access.finish()}
        }
    }
    @Test fun restrictedWriteDoesNotReplaceExisting(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        val old=LocalTranscript(model,listOf(TranscriptSegment(0,2,"старый")))
        a.saveTranscript(ids.first(),old)
        a.authorizeAsrQueue(q,{0L},1000).use{access->
            access.begin(model.sha256)
            assertThrows(IllegalStateException::class.java){access.saveCurrentTranscript(LocalTranscript(model,emptyList()))}
        }
        assertEquals(old,a.transcript(ids.first()))
    }
    @Test fun revokedGrantCannotBeBegun(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        val access=a.authorizeAsrQueue(q,{0L},1000)
        access.close()
        assertThrows(SecurityException::class.java){access.begin(model.sha256)}
        assertThrows(IllegalArgumentException::class.java){a.authorizeAsrQueue(q,{0L},AsrQueueAccess.MAX_DURATION_MS+1)}
    }
    @Test fun backgroundGrantSurvivesOnlyForegroundRevocation(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        var allowed=true
        a.authorizeBackgroundAsrQueue(q,{0L},1000){allowed}.use{access->
            a.revoke()
            assertFalse(a.isAuthorized())
            access.begin(model.sha256)
            access.openCurrentAudio().use{audio->
                assertEquals(1,audio.readAt(0,ByteArray(1),0,1))
                allowed=false
                assertThrows(SecurityException::class.java){audio.readAt(0,ByteArray(1),0,1)}
                allowed=true
                assertFalse(access.isAuthorized())
            }
        }
    }
    @Test fun backgroundGrantRequiresAuthAndConsent(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        assertThrows(IllegalStateException::class.java){a.authorizeBackgroundAsrQueue(q,{0L},1000){false}}
        a.revoke()
        assertThrows(SecurityException::class.java){a.authorizeBackgroundAsrQueue(q,{0L},1000){true}}
    }
    @Test fun backgroundGrantExpiresBeforeCommit(){
        val (a,ids,_)=fixture()
        val q=PendingAsrQueue(model.sha256,ids)
        a.saveAsrQueue(q)
        var now=0L
        a.authorizeBackgroundAsrQueue(q,{now},1000){true}.use{access->
            access.begin(model.sha256)
            now=1000
            assertThrows(SecurityException::class.java){access.saveCurrentTranscript(LocalTranscript(model,emptyList()))}
        }
        assertNull(a.transcript(ids.first()))
        assertEquals(q,a.pendingAsrQueue())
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
