// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

/** Anonymous labels scoped to one conversation. No name or cross-call identity inferred. */
object SpeakerLabels {
    const val MAX_SPEAKERS=8
    fun code(number:Int):String {
        require(number in 1..MAX_SPEAKERS)
        return "speaker-"+number
    }
    fun number(code:String?):Int? = code?.removePrefix("speaker-")?.toIntOrNull()
        ?.takeIf{it in 1..MAX_SPEAKERS && code=="speaker-"+it}
    fun relabel(transcript:LocalTranscript,index:Int,fingerprint:String,number:Int?):LocalTranscript {
        require(index in transcript.segments.indices)
        val old=transcript.segments[index]
        require(TaskSourceFingerprint.of(old)==fingerprint) {"Segment has changed"}
        val label=number?.let(::code)
        if(old.speaker==label)return transcript
        return transcript.copy(segments=transcript.segments.toMutableList().apply{set(index,old.copy(speaker=label))})
    }
}
