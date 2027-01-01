// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.archive.ArchiveRecording
import com.dpsmpx.dpcall.archive.AuthorizedArchive
import com.dpsmpx.dpcall.archive.SpeechExcerpt
import java.io.IOException

internal object ArchiveExcerptDecoder {
    private class Complete : RuntimeException(null, null, false, false)

    fun read(archive: AuthorizedArchive, record: ArchiveRecording, startMs: Int, output: ShortArray,
             cancelled: () -> Boolean): Int {
        val start = System.nanoTime()
        fun stop(): Boolean {
            if (System.nanoTime() - start > 8_000_000_000L) throw IOException("Preview timeout")
            return cancelled()
        }
        return archive.withRecordingAudio(record, ::stop) { source, guard ->
            if (record.displayName.endsWith(".wav", ignoreCase = true)) {
                try {
                    return@withRecordingAudio SpeechExcerpt(startMs, output, guard).use { it.readWav(source) }
                } catch (_: IllegalArgumentException) {
                    // A non-PCM WAV may still be supported by the platform.
                    guard()
                }
            }
            SpeechExcerpt(startMs, output, guard).use { clip ->
                try {
                    AndroidPcmDecoder.decodeRaw(source, { guard(); false }, startMs * 1000L) { pcm, rate, channels, pts ->
                        clip.accept(pcm, rate, channels, pts)
                        if (clip.complete) throw Complete()
                    }
                } catch (_: Complete) { guard() }
                clip.finish()
            }
        }
    }
}
