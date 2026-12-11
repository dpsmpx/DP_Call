// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException

/** Foreground, explicit, resumable queue. It stores UUIDs, never names or text.
 * Existing authenticated transcripts are preserved and skipped on resume. */
data class PendingAsrQueue(val modelHash: String, val ids: List<UUID>, val completed: Int = 0,
    val recognized:Int=0,val existing:Int=0,val skipped:Int=0,val automatic:Boolean=false) {
    init {
        require(modelHash.matches(Regex("[0-9a-f]{64}")))
        require(ids.size in 1..MAX_RECORDS && ids.distinct().size == ids.size)
        require(completed in 0..ids.size)
        require(recognized in 0..completed && existing in 0..completed && skipped in 0..completed)
        require(recognized.toLong()+existing+skipped<=completed)
    }
    val remaining: Int get() = ids.size-completed
    val unclassified:Int get()=completed-recognized-existing-skipped
    val currentId:UUID? get()=ids.getOrNull(completed)
    fun advance(): PendingAsrQueue = copy(completed = completed+1)
    fun advanceRecognized()=copy(completed=completed+1,recognized=recognized+1)
    fun advanceExisting(count:Int=1):PendingAsrQueue{
        require(count in 1..remaining)
        return copy(completed=completed+count,existing=existing+count)
    }
    fun advanceSkipped()=copy(completed=completed+1,skipped=skipped+1)
    companion object { const val MAX_RECORDS = 20_000 }
}
internal object PendingQueueCodec {
    const val MAX_BYTES = 400_000L
    fun write(queue: PendingAsrQueue, output: OutputStream) {
        val out = DataOutputStream(output)
        out.writeInt(3)
        out.writeUTF(queue.modelHash)
        out.writeInt(queue.completed)
        out.writeInt(queue.recognized)
        out.writeInt(queue.existing)
        out.writeInt(queue.skipped)
        out.writeBoolean(queue.automatic)
        out.writeInt(queue.ids.size)
        queue.ids.forEach { out.writeLong(it.mostSignificantBits); out.writeLong(it.leastSignificantBits) }
        out.flush()
    }
    fun read(input: InputStream): PendingAsrQueue {
        val data = DataInputStream(input)
        val version=data.readInt()
        if(version !in 1..3)throw IOException("Unsupported queue version")
        val hash = data.readUTF()
        val completed = data.readInt()
        val recognized=if(version>=2)data.readInt() else 0
        val existing=if(version>=2)data.readInt() else 0
        val skipped=if(version>=2)data.readInt() else 0
        val automatic=if(version>=3)data.readBoolean() else false
        val count = data.readInt()
        if (count !in 1..PendingAsrQueue.MAX_RECORDS) throw IOException("Invalid queue size")
        val ids = List(count) { UUID(data.readLong(),data.readLong()) }
        if (data.read() != -1) throw IOException("Unexpected queue data")
        return PendingAsrQueue(hash,ids,completed,recognized,existing,skipped,automatic)
    }
}
class ResumableAsrRunner(private val archive: AuthorizedArchive) {
    /** Each successful transcript is committed first; then checkpoint advances.
     * If interrupted between writes, resume authenticates the existing transcript
     * and does not repeat recognition. Failed or cancelled item stays pending. */
    fun run(engine: LocalAsrEngine, cancelled: () -> Boolean = { false },
            progress: (PendingAsrQueue) -> Unit = {}, onSegment: (UUID,TranscriptSegment) -> Unit = { _,_ -> }) {
        runLazy(engine.model.sha256,{action->action(engine)},cancelled,progress,onSegment)
    }

    /** Authenticate existing transcripts before loading the native engine. The
     * provider is invoked at most once and only when recognition is required. */
    fun runLazy(modelHash:String,withEngine:((LocalAsrEngine)->Unit)->Unit,
                cancelled:()->Boolean={false},progress:(PendingAsrQueue)->Unit={},
                onSegment:(UUID,TranscriptSegment)->Unit={_,_->}){
        val initial=archive.pendingAsrQueue()?:return
        require(initial.modelHash==modelHash)
        if(initial.remaining==0){
            if(cancelled()||!archive.isAuthorized())throw CancellationException("Queue cancelled")
            progress(initial)
            if(cancelled()||!archive.isAuthorized())throw CancellationException("Queue cancelled")
            archive.clearAsrQueue()
            return
        }
        archive.authorizeAsrQueue(initial,{System.nanoTime()/1_000_000L},AsrQueueAccess.MAX_DURATION_MS).use{access->
            runAuthorized(access,modelHash,withEngine,cancelled,progress,onSegment)
        }
    }

    companion object{
    /** No generic archive handle is passed to the runner. */
    fun runAuthorized(access:AsrQueueAccess,modelHash:String,withEngine:((LocalAsrEngine)->Unit)->Unit,
                      cancelled:()->Boolean={false},progress:(PendingAsrQueue)->Unit={},
                      onSegment:(UUID,TranscriptSegment)->Unit={_,_->}){
        access.begin(modelHash)
        try{
        var queue=access.queue()
        fun check(){if(cancelled()||!access.isAuthorized())throw CancellationException("Queue cancelled")}
        fun commit(next:PendingAsrQueue){
            check()
            access.advance(next)
            queue=next
            progress(queue)
        }
        // Group contiguous authenticated existing items: replay is safe after
        // interruption, and each group avoids up to 31 redundant queue writes.
        fun skipExisting(){
            while(queue.remaining>0){
                check()
                var count=0
                while(count<minOf(32,queue.remaining)){
                    check()
                    if(!access.hasTranscript(queue.ids[queue.completed+count]))break
                    count++
                }
                if(count==0)return
                commit(queue.advanceExisting(count))
                if(count<32)return
            }
        }
        check()
        progress(queue)
        skipExisting()
        if(queue.remaining>0)withEngine{engine->
            require(engine.model.sha256==modelHash)
            while(queue.remaining>0){
                check()
                val id=requireNotNull(queue.currentId)
                // Never overwrite an authenticated transcript, including a
                // result committed before a previous checkpoint was saved.
                if(access.hasTranscript(id))commit(queue.advanceExisting())
                else{
                    val result=access.openCurrentAudio().use{audio->
                        engine.transcribe(audio,{cancelled()||!access.isAuthorized()}){segment->
                            check();onSegment(id,segment)
                        }
                    }
                    check()
                    require(result.model==engine.model)
                    access.saveCurrentTranscript(result)
                    commit(queue.advanceRecognized())
                }
                skipExisting()
            }
        }
        check()
        check(queue.remaining==0){"ASR provider did not finish queue"}
        access.finish()
        }finally{access.close()}
    }
    }
}
