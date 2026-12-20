// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks

import com.dpsmpx.dpcall.archive.LocalTranscript

enum class TaskEvidenceStatus { CURRENT, CHANGED, MISSING, LEGACY, AMBIGUOUS, UNAVAILABLE }
data class TaskEvidenceReview(val status:TaskEvidenceStatus,val quote:String?=null)

internal data class TaskEvidenceLocation(val status: TaskEvidenceStatus, val index: Int? = null)

object TaskEvidenceChecks {
    fun review(task: CallTask, transcript: LocalTranscript?, guard: () -> Unit = {}): TaskEvidenceReview {
        val location = locate(task, transcript, guard)
        return TaskEvidenceReview(location.status, location.index?.let { requireNotNull(transcript).segments[it].text })
    }

    /** Review and navigation must agree even if several segments share a time range. */
    internal fun locate(task: CallTask, transcript: LocalTranscript?, guard: () -> Unit): TaskEvidenceLocation {
        guard()
        val evidence = task.evidence ?: return TaskEvidenceLocation(TaskEvidenceStatus.MISSING)
        val fingerprint = task.sourceFingerprint ?: return TaskEvidenceLocation(TaskEvidenceStatus.LEGACY)
        if (transcript == null) return TaskEvidenceLocation(TaskEvidenceStatus.MISSING)
        var sameTime = false
        var found: Int? = null
        for ((index, segment) in transcript.segments.withIndex()) {
            guard()
            if (segment.startMs != evidence.startMs || segment.endMs != evidence.endMs) continue
            sameTime = true
            if (TaskSourceFingerprint.of(segment) != fingerprint) continue
            if (found != null) {
                guard()
                return TaskEvidenceLocation(TaskEvidenceStatus.AMBIGUOUS)
            }
            found = index
        }
        guard()
        return when {
            found != null -> TaskEvidenceLocation(TaskEvidenceStatus.CURRENT, found)
            sameTime -> TaskEvidenceLocation(TaskEvidenceStatus.CHANGED)
            else -> TaskEvidenceLocation(TaskEvidenceStatus.MISSING)
        }
    }
}
