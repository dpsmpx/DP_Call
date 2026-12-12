// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.InputStream
import java.util.Locale
import java.util.UUID

/** Platform adapters supply a fresh read-only stream. Source names never become paths. */
data class AudioSource(
    val displayName: String,
    val sizeHint: Long? = null,
    val modifiedAtMs: Long? = null,
    val open: () -> InputStream
)

data class P2pRecordingOrigin(val journalId:UUID,val direction:PcmDirection)

data class ArchiveRecording(
    val id: UUID,
    val displayName: String,
    val byteCount: Long,
    val sha256: String,
    val importedAtMs: Long,
    val sourceModifiedAtMs: Long?,
    val p2pOrigin:P2pRecordingOrigin?=null
)

sealed interface ImportResult {
    data class Added(val recording: ArchiveRecording) : ImportResult
    data class Duplicate(val existing: ArchiveRecording) : ImportResult
    data class Rejected(val reason: Reason) : ImportResult
    enum class Reason { UNSUPPORTED_FORMAT, EMPTY, INVALID_NAME }
}

interface ArchiveStore {
    fun import(source: AudioSource): ImportResult
    fun list(): List<ArchiveRecording>
}

object ImportPolicy {
    val extensions: Set<String> = setOf("mp3", "wav", "flac", "m4a", "aac", "amr", "ogg", "opus", "3gp")
    fun rejection(name: String): ImportResult.Reason? {
        if (name.isBlank() || name.toByteArray(Charsets.UTF_8).size > 4096 ||
            name.any { it.isISOControl() }) return ImportResult.Reason.INVALID_NAME
        if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in extensions)
            return ImportResult.Reason.UNSUPPORTED_FORMAT
        return null
    }
}
