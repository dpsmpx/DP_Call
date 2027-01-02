// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** One rollback slot, published in the same authenticated file as the active text. */
data class TranscriptVersions(val active: LocalTranscript, val previous: LocalTranscript? = null)

/** A review belongs to one unlocked session and one exact recording. Never persist a draft. */
class TranscriptReview internal constructor(
    internal val owner: AuthorizedArchive, val record: ArchiveRecording,
    internal val baseline: TranscriptVersions?, val candidate: LocalTranscript, val restoring: Boolean
) {
    val current get() = baseline?.active
    val displacesPrevious get() = !restoring && baseline?.previous != null
    // Compare entire transcripts off the UI thread, including labels and corrections.
    val unchanged = candidate == current
    val selectable = current == null || (!unchanged && (restoring || candidate.segments.isNotEmpty()))
}
