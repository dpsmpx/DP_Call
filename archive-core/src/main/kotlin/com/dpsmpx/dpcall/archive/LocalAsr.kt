// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.Closeable
import java.io.InputStream

/** No network credentials or remote endpoint in this interface. Backend is platform-local. */
data class AsrModel(
    val id: String,
    val revision: String,
    val backend: String,
    val license: String,
    override val sha256: String,
    override val bytes: Long,
    val language: String = "ru"
) : ModelWeight {
    init {
        require(id.isNotBlank() && revision.isNotBlank() && backend.isNotBlank() && license.isNotBlank())
        require(sha256.matches(Regex("[0-9a-f]{64}")) && bytes > 0 && language == "ru")
    }
}

data class TranscriptSegment(val startMs: Long, val endMs: Long, val text: String, val speaker: String? = null) {
    init { require(startMs >= 0 && endMs >= startMs && text.isNotBlank()) }
}

data class LocalTranscript(val model: AsrModel, val segments: List<TranscriptSegment>,
    val diarization:DiarizationRun?=null,val originalTexts:Map<Int,String> = emptyMap(),
    val originalWordTimings: Map<Int, List<TranscriptWord>> = emptyMap()) {
    // Human changes have no reliable alignment. Restoring the original re-enables it.
    fun wordsAt(index: Int): List<TranscriptWord> =
        if (index in originalTexts) emptyList() else originalWordTimings[index].orEmpty()


    init {
        require(segments.zipWithNext().all { (a,b) -> a.startMs <= b.startMs })
        require(originalTexts.all{(index,text)->index in segments.indices&&text!=segments[index].text&&TranscriptCorrections.validText(text)})
        var remaining = TranscriptWord.MAX_TOTAL
        for ((index, words) in originalWordTimings) {
            require(index in segments.indices && words.size <= remaining)
            val row = segments[index]
            require(TranscriptWord.matches(row, originalTexts[index] ?: row.text, words))
            remaining -= words.size
        }
        require(diarization==null || diarization.originalLabels.size==segments.size)
        if(diarization!=null) require(segments.indices.all{ i ->
            i in diarization.reviewed || SpeakerLabels.number(segments[i].speaker)==diarization.originalLabels[i]
        })
    }
}

interface LocalAsrEngine : Closeable {
    val model: AsrModel
    /** Backend decodes/streams locally, honors cancellation and reports timed segments.
     * Implementation must not upload audio, text, logs or embeddings. */
    fun transcribe(audio: SeekableAudio, cancelled: () -> Boolean,
                   onSegment: (TranscriptSegment) -> Unit): LocalTranscript
}

/** Validates exact model file bytes before installation. Caller owns the stream. */
object ModelIntegrity {
    fun verify(input: InputStream, model: ModelWeight, cancelled: () -> Boolean = { false }): Boolean {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            if (cancelled()) throw java.util.concurrent.CancellationException("Model verification canceled")
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            if (n.toLong() > model.bytes - size) return false
            size += n
            md.update(buffer,0,n)
        }
        if (cancelled()) throw java.util.concurrent.CancellationException("Model verification canceled")
        return size == model.bytes && md.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == model.sha256
    }
}
