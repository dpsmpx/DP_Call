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
    fun revoke() = session.revoke()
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
