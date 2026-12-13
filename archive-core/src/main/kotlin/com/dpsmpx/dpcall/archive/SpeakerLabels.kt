// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

/** Anonymous labels scoped to one conversation. No name or cross-call identity inferred. */
object SpeakerLabels {
    const val MAX_SPEAKERS=8
    private val codes = List(MAX_SPEAKERS) { "speaker-"+(it+1) }
    private val numbers = codes.withIndex().associate { it.value to (it.index+1) }

    fun code(number:Int):String {
        require(number in 1..MAX_SPEAKERS)
        return codes[number-1]
    }
    fun number(code:String?):Int? = if(code==null)null else numbers[code]
    fun relabel(transcript:LocalTranscript,index:Int,fingerprint:String,number:Int?):LocalTranscript {
        require(index in transcript.segments.indices)
        val old=transcript.segments[index]
        require(TaskSourceFingerprint.of(old)==fingerprint) {"Segment has changed"}
        val label=number?.let(::code)
        val reviewed=transcript.diarization?.markReviewed(index)
        if(old.speaker==label && reviewed==transcript.diarization)return transcript
        val segments=if(old.speaker==label) transcript.segments else transcript.segments.toMutableList().apply{set(index,old.copy(speaker=label))}
        return transcript.copy(segments=segments,diarization=reviewed)
    }
}
