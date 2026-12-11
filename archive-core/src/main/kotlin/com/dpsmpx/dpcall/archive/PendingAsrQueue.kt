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
data class PendingAsrQueue(val modelHash: String, val ids: List<UUID>, val completed: Int = 0) {
    init {
        require(modelHash.matches(Regex("[0-9a-f]{64}")))
        require(ids.size in 1..MAX_RECORDS && ids.distinct().size == ids.size)
        require(completed in 0..ids.size)
    }
    val remaining: Int get() = ids.size-completed
    fun advance(): PendingAsrQueue = copy(completed = completed+1)
    companion object { const val MAX_RECORDS = 20_000 }
}
internal object PendingQueueCodec {
    const val MAX_BYTES = 400_000L
    fun write(queue: PendingAsrQueue, output: OutputStream) {
        val out = DataOutputStream(output)
        out.writeInt(1)
        out.writeUTF(queue.modelHash)
        out.writeInt(queue.completed)
        out.writeInt(queue.ids.size)
        queue.ids.forEach { out.writeLong(it.mostSignificantBits); out.writeLong(it.leastSignificantBits) }
        out.flush()
    }
    fun read(input: InputStream): PendingAsrQueue {
        val data = DataInputStream(input)
        if (data.readInt() != 1) throw IOException("Unsupported queue version")
        val hash = data.readUTF()
        val completed = data.readInt()
        val count = data.readInt()
        if (count !in 1..PendingAsrQueue.MAX_RECORDS) throw IOException("Invalid queue size")
        val ids = List(count) { UUID(data.readLong(),data.readLong()) }
        if (data.read() != -1) throw IOException("Unexpected queue data")
        return PendingAsrQueue(hash,ids,completed)
    }
}
class ResumableAsrRunner(private val archive: AuthorizedArchive) {
    /** Each successful transcript is committed first; then checkpoint advances.
     * If interrupted between writes, resume authenticates the existing transcript
     * and does not repeat recognition. Failed or cancelled item stays pending. */
    fun run(engine: LocalAsrEngine, cancelled: () -> Boolean = { false },
            progress: (PendingAsrQueue) -> Unit = {}, onSegment: (UUID,TranscriptSegment) -> Unit = { _,_ -> }) {
        var queue = archive.pendingAsrQueue() ?: return
        require(queue.modelHash == engine.model.sha256)
        fun check() { if (cancelled() || !archive.isAuthorized()) throw CancellationException("Queue cancelled") }
        progress(queue)
        while (queue.remaining > 0) {
            check()
            val id = queue.ids[queue.completed]
            if (archive.transcript(id) == null) {
                TranscriptionRunner(archive).run(listOf(id),engine,cancelled,onSegment = onSegment)
            }
            check()
            queue = queue.advance()
            archive.saveAsrQueue(queue)
            progress(queue)
        }
        check()
        archive.clearAsrQueue()
    }
}
