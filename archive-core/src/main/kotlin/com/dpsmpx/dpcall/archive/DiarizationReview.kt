// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Model provenance and anonymous labels only. No embeddings, identity or names.
 * Original estimates remain immutable when the user reviews a segment. */
data class DiarizationRun(val modelHash:String,val algorithm:String,
    val originalLabels:List<Int?>,val reviewed:Set<Int> = emptySet()) {
    init {
        require(modelHash.matches(Regex("[0-9a-f]{64}")))
        require(algorithm.matches(Regex("[a-zA-Z0-9._-]{1,128}")))
        require(originalLabels.size<=200_000 && originalLabels.all{it==null || it in 1..SpeakerLabels.MAX_SPEAKERS})
        require(reviewed.all{it in originalLabels.indices})
    }
    fun markReviewed(index:Int):DiarizationRun {
        require(index in originalLabels.indices)
        return if(index in reviewed) this else copy(reviewed=reviewed+index)
    }
    companion object {
        const val VOSK_COSINE_V1="vosk-cosine-v1"
        fun from(hash:String,segments:List<TranscriptSegment>) =
            DiarizationRun(hash,VOSK_COSINE_V1,segments.map{SpeakerLabels.number(it.speaker)})
    }
}

/** Segment-based diagnostic, not DER: timestamps can overlap and recognition
 * can omit speech. Counts refer only to recognized utterances, not all audio. */
data class DiarizationSummary(val total:Int,val automaticallyLabeled:Int,val currentlyLabeled:Int,
    val reviewed:Int,val changed:Int,val speakers:Int) {
    companion object {
        fun from(value:LocalTranscript):DiarizationSummary {
            val run=value.diarization
            val labels=value.segments.map{SpeakerLabels.number(it.speaker)}
            return DiarizationSummary(labels.size,run?.originalLabels?.count{it!=null} ?: 0,
                labels.count{it!=null},run?.reviewed?.size ?: 0,
                run?.reviewed?.count{labels[it]!=run.originalLabels[it]} ?: 0,
                labels.filterNotNull().toSet().size)
        }
    }
}

enum class SpeakerReviewFilter { ALL, UNKNOWN, UNREVIEWED, REVIEWED, CHANGED }
object SpeakerReview {
    fun indices(value:LocalTranscript,filter:SpeakerReviewFilter):List<Int> {
        val run=value.diarization
        return value.segments.indices.filter { i ->
            when(filter) {
                SpeakerReviewFilter.ALL -> true
                SpeakerReviewFilter.UNKNOWN -> SpeakerLabels.number(value.segments[i].speaker)==null
                SpeakerReviewFilter.UNREVIEWED -> run!=null && i !in run.reviewed
                SpeakerReviewFilter.REVIEWED -> run!=null && i in run.reviewed
                SpeakerReviewFilter.CHANGED -> run!=null && i in run.reviewed &&
                    SpeakerLabels.number(value.segments[i].speaker)!=run.originalLabels[i]
            }
        }
    }
}
