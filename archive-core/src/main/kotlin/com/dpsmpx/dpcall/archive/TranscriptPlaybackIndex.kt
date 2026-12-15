// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Earliest still-active interval, including overlaps. No text is retained by the index. */
class TranscriptPlaybackIndex(transcript:LocalTranscript){
    private val starts=LongArray(transcript.segments.size)
    private val maxEnds=LongArray(transcript.segments.size)
    init{
        var high=0L
        for((i,row) in transcript.segments.withIndex()){
            starts[i]=row.startMs
            if(row.endMs>row.startMs)high=maxOf(high,row.endMs)
            maxEnds[i]=high
        }
    }
    fun activeAt(ms:Long):Int?{
        if(ms<0)return null
        var lo=0;var hi=maxEnds.size
        while(lo<hi){
            val mid=lo+(hi-lo)/2
            if(maxEnds[mid]<=ms)lo=mid+1 else hi=mid
        }
        return lo.takeIf{it<starts.size&&starts[it]<=ms}
    }
}
data class PlaybackRepeat private constructor(val recordingId:UUID,val segmentIndex:Int,val startMs:Long,val endMs:Long){
    fun contains(ms:Long)=ms>=startMs&&ms<endMs
    fun boundaryReached(ms:Long)=ms>=endMs
    companion object{
        fun from(recordingId:UUID,index:Int,segment:TranscriptSegment,durationMs:Long):PlaybackRepeat?{
            if(index<0||durationMs !in 1..Int.MAX_VALUE.toLong()||segment.startMs>=segment.endMs||
                segment.endMs>durationMs)return null
            return PlaybackRepeat(recordingId,index,segment.startMs,segment.endMs)
        }
    }
}
