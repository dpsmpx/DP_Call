// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

data class CatalogInspection(val records:List<ArchiveRecording>,val metadataFailures:Int)
data class TranscriptSearchReport(
    val hits: List<TranscriptHit>,
    val metadataFailures: Int,
    val transcriptFailures: Int,
    val labels: Map<java.util.UUID, RecordingLabel> = emptyMap()
)
