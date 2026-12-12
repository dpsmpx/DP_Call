// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks

import com.dpsmpx.dpcall.archive.LocalTranscript

enum class TaskEvidenceStatus { CURRENT, CHANGED, MISSING, LEGACY, AMBIGUOUS, UNAVAILABLE }
data class TaskEvidenceReview(val status:TaskEvidenceStatus,val quote:String?=null)
object TaskEvidenceChecks{
    fun review(task:CallTask,transcript:LocalTranscript?,guard:()->Unit={}):TaskEvidenceReview{
        guard()
        val evidence=task.evidence?:return TaskEvidenceReview(TaskEvidenceStatus.MISSING)
        val fingerprint=task.sourceFingerprint?:return TaskEvidenceReview(TaskEvidenceStatus.LEGACY)
        if(transcript==null)return TaskEvidenceReview(TaskEvidenceStatus.MISSING)
        var matchCount=0;var exactCount=0;var quote:String?=null
        for(segment in transcript.segments){
            guard()
            if(segment.startMs!=evidence.startMs||segment.endMs!=evidence.endMs)continue
            matchCount++
            if(TaskSourceFingerprint.of(segment)==fingerprint){exactCount++;quote=segment.text}
        }
        guard()
        return when{
            exactCount==1->TaskEvidenceReview(TaskEvidenceStatus.CURRENT,quote)
            exactCount>1->TaskEvidenceReview(TaskEvidenceStatus.AMBIGUOUS)
            matchCount>0->TaskEvidenceReview(TaskEvidenceStatus.CHANGED)
            else->TaskEvidenceReview(TaskEvidenceStatus.MISSING)
        }
    }
}
