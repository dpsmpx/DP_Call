// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskEvidenceStatus

/** Session-only navigation target. A failed lookup never carries transcript data. */
sealed interface TaskSourceResult {
    data class Found(val recording: ArchiveRecording, val transcript: LocalTranscript, val index: Int,
                     val hasPrevious: Boolean = false) : TaskSourceResult
    data class Rejected(val status: TaskEvidenceStatus) : TaskSourceResult
}
