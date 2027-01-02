// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.archive.*
import android.os.SystemClock
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.RnnoiseWeights
import com.dpsmpx.dpcall.webrtc.SoundChannel
import kotlinx.serialization.json.*
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlin.math.roundToLong

/** Native Vosk, one recognizer per recording, no speaker attribution invented. */
internal class VoskAsrEngine(
    override val model: AsrModel, private val nativeModel: Model,
    private val speakerModel: SpeakerModel? = null, private val speakerModelHash: String? = null,
    private val normalize: Boolean = false, private val onQuality: ((PcmSignalQuality) -> Unit)? = null,
    private val onPerformance: ((AsrPerformance) -> Unit)? = null,
    private val noise: NoiseLevel = NoiseLevel.OFF, private val weights: RnnoiseWeights? = null
) : LocalAsrEngine {
    init { require((speakerModel==null)==(speakerModelHash==null)) }
    override fun transcribe(audio: SeekableAudio, cancelled: () -> Boolean, onSegment: (TranscriptSegment)->Unit): LocalTranscript =
        recognize(audio, cancelled, null, onSegment)

    /** Candidate text only. Recognition timings are relative to the selected interval. */
    fun phrase(audio: SeekableAudio, segment: TranscriptSegment, cancelled: () -> Boolean): String? {
        check(speakerModel == null)
        val window = PhraseWindow(segment.startMs, segment.endMs)
        val result = recognize(audio, cancelled, window) {}
        val text = result.segments.joinToString(" ") { it.text }
        if (text.isBlank()) return null
        require(TranscriptCorrections.validText(text))
        return text
    }

    private fun recognize(audio: SeekableAudio, cancelled: () -> Boolean, window: PhraseWindow?,
                          onSegment: (TranscriptSegment) -> Unit): LocalTranscript {
        val started=if(onPerformance!=null)SystemClock.elapsedRealtimeNanos() else 0L
        var decodedSamples=0L
        val segments = ArrayList<TranscriptSegment>()
        val timings = linkedMapOf<Int, List<TranscriptWord>>()
        // The phrase editor proposes text only, with relative timestamps.
        var remainingWords = if (window == null) TranscriptWord.MAX_TOTAL else 0
        val signal=if(normalize||onQuality!=null)SpeechSignalProcessor(normalize) else null
        SpeakerClustering().use { clustering ->
        Recognizer(nativeModel,16_000f).use { recognizer ->
            if(speakerModel!=null) recognizer.setSpeakerModel(speakerModel)
            recognizer.setWords(true)
            fun acceptResult(raw: String) {
                if (cancelled()) throw CancellationException("ASR cancelled")
                VoskResultParser.parse(raw, remainingWords)?.let { result ->
                    val segment = result.segment
                    val number=if(speakerModel!=null) VoskSpeakerResult.assign(raw,clustering) else null
                    val it=segment.copy(speaker=number?.let(SpeakerLabels::code))
                    if (segments.size >= 200_000) throw IOException("Too many segments")
                    if (segments.lastOrNull()?.startMs?.let { previous -> previous > it.startMs } == true)
                        throw IOException("Unordered ASR results")
                    if (result.words.isNotEmpty()) {
                        timings[segments.size] = result.words
                        remainingWords -= result.words.size
                    }
                    segments.add(it)
                    onSegment(it)
                }
            }
            fun feed(pcm: ShortArray, count: Int) {
                if(onPerformance!=null)decodedSamples+=count.toLong()
                signal?.process(pcm,count)
                if (recognizer.acceptWaveForm(pcm,count)) acceptResult(recognizer.result)
            }
            if (noise == NoiseLevel.OFF) {
                AndroidPcmDecoder.decode(audio, cancelled, phrase = window, consume = ::feed)
            } else {
                ArchiveSpeechFilter.open(SoundChannel(noise), requireNotNull(weights), realtime = false,
                    guard = { if (cancelled()) throw CancellationException("ASR cancelled") }, consume = ::feed
                ).use { filter ->
                    AndroidPcmDecoder.decode(audio, cancelled, phrase = window, consume = filter::accept)
                    filter.finish()
                }
            }
            acceptResult(recognizer.finalResult)
        }
        }
        if(cancelled())throw CancellationException("ASR cancelled")
        signal?.let{onQuality?.invoke(it.quality())}
        val transcript = LocalTranscript(model, segments, speakerModelHash?.let { DiarizationRun.from(it, segments) },
            originalWordTimings = timings)
        onPerformance?.invoke(AsrPerformance(decodedSamples,(SystemClock.elapsedRealtimeNanos()-started).coerceAtLeast(0L)))
        return transcript
    }
    override fun close() { /* repository owns native Model */ }
}

internal object VoskResultParser {
    data class Result(val segment: TranscriptSegment, val words: List<TranscriptWord>)

    fun segment(raw: String): TranscriptSegment? = parse(raw, 0)?.segment

    fun parse(raw: String, remaining: Int = TranscriptWord.MAX_TOTAL): Result? {
        if (raw.length > 2_000_000) throw IOException("ASR result exceeds limit")
        val root = Json.parseToJsonElement(raw).jsonObject
        val text = root["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) return null
        val words = root["result"]?.jsonArray ?: throw IOException("ASR result has no timing")
        if (words.isEmpty()) throw IOException("ASR result has no words")
        fun time(word: JsonElement, key: String): Long {
            val seconds = word.jsonObject[key]?.jsonPrimitive?.doubleOrNull ?: throw IOException("Missing ASR time")
            if (!seconds.isFinite() || seconds < 0 || seconds > Long.MAX_VALUE/1000.0) throw IOException("Invalid ASR time")
            return (seconds*1000).roundToLong()
        }
        var start = -1L
        var end = -1L
        var previous = -1L
        var aligned = words.size <= minOf(remaining, TranscriptWord.MAX_PER_SEGMENT) &&
            text.length <= TranscriptCorrections.MAX_TEXT_BYTES
        val timings = ArrayList<TranscriptWord>()
        var cursor = 0
        for (word in words) {
            val a = time(word,"start")
            val b = time(word,"end")
            if (a < previous || b < a) throw IOException("Invalid ASR word order")
            if (aligned) {
                val token = (word.jsonObject["word"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                while (cursor < text.length && text[cursor].isWhitespace()) cursor++
                if (token.isNullOrBlank() || !text.startsWith(token, cursor) ||
                    a >= b || b > Int.MAX_VALUE || a < end) {
                    aligned = false
                } else {
                    val score = (word.jsonObject["conf"] as? JsonPrimitive)?.takeUnless { it.isString }
                        ?.doubleOrNull?.takeIf { it in 0.0..1.0 }?.let { (it * 1000).toInt() }
                    timings.add(TranscriptWord(cursor, cursor + token.length, a, b, score))
                    cursor += token.length
                }
            }
            if (start < 0) start = a
            previous = a
            end = maxOf(end,b)
        }
        val segment = TranscriptSegment(start, end, text)
        // Optional annotations must never invalidate a usable utterance.
        return Result(segment, if (aligned && TranscriptWord.matches(segment, text, timings)) timings else emptyList())
    }
}
