// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.FilterInputStream
import java.io.OutputStream
import java.util.UUID

/** Explicit foreground access boundary. A separate restricted worker API is required
 * for opted-in locked-screen processing; do not extend foreground sessions to workers. */
class AuthorizedArchive(
    private val store: EncryptedArchiveStore,
    private val session: ArchiveSessionPolicy
) {
    private val searchLock = Any()
    private val indexCache = java.util.concurrent.atomic.AtomicReference<TranscriptIndex?>()
    fun revoke() {
        session.revoke()
        // Do not block the UI while an IO search unwinds; no cache remains reachable here.
        indexCache.set(null)
    }
    fun isAuthorized(): Boolean = session.isAuthorized()
    private fun guard() { if (!session.isAuthorized()) throw SecurityException("Archive locked") }

    fun list(): List<ArchiveRecording> {
        guard()
        return store.list().also { guard() }
    }

    fun import(source: AudioSource): ImportResult {
        guard()
        val guarded = source.copy(open = {
            guard()
            object : FilterInputStream(source.open()) {
                override fun read(): Int { guard(); return super.read() }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    guard()
                    return super.read(b, off, len)
                }
            }
        })
        return store.importChecked(guarded, ::guard).also { guard() }
    }

    fun openAudio(id: UUID): SeekableAudio {
        guard()
        return store.openAudio(id, ::guard)
    }

    fun saveTranscript(id: UUID, transcript: LocalTranscript) {
        guard()
        synchronized(searchLock) {
            try { store.saveTranscript(id,transcript,::guard) }
            finally { indexCache.getAndSet(null)?.close() }
        }
    }

    fun transcript(id: UUID): LocalTranscript? {
        guard()
        return store.readTranscript(id,::guard)
    }

    fun saveAsrQueue(queue: PendingAsrQueue) { guard(); store.saveAsrQueue(queue,::guard) }
    fun pendingAsrQueue(): PendingAsrQueue? { guard(); return store.pendingAsrQueue(::guard) }
    fun clearAsrQueue() { guard(); store.clearAsrQueue(::guard) }

    fun searchTranscripts(query: String, filter: TranscriptSearchFilter = TranscriptSearchFilter(),
                          limit: Int = 50, cancelled: () -> Boolean = { false }): List<TranscriptHit> = synchronized(searchLock) {
        guard()
        val index = indexCache.get() ?: buildTranscriptIndex(cancelled).also {
            guard()
            indexCache.set(it)
            if (!isAuthorized()) { indexCache.compareAndSet(it,null); it.close(); guard() }
        }
        try { index.search(query,limit,filter,cancelled).also { guard() } }
        finally { if (!isAuthorized()) { indexCache.compareAndSet(index,null); index.close() } }
    }

    fun buildTranscriptIndex(cancelled: () -> Boolean = { false }): TranscriptIndex {
        guard()
        val index = TranscriptIndex(::guard)
        try {
            for (record in list()) {
                if (cancelled()) throw java.util.concurrent.CancellationException("Index cancelled")
                transcript(record.id)?.let { index.add(record.id,it,cancelled) }
            }
            guard()
            return index
        } catch (e: Throwable) { index.close(); throw e }
    }

    /** The caller must discard private output if any exception occurs. */
    fun copyVerified(id: UUID, output: OutputStream): ArchiveRecording {
        guard()
        val guarded = object : OutputStream() {
            override fun write(b: Int) { guard(); output.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) { guard(); output.write(b, off, len) }
        }
        return store.copyVerified(id, guarded).also { guard() }
    }
}
