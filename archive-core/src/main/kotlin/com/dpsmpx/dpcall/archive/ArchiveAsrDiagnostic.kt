// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

data class ArchiveAsrDiagnostic(val records:Int,val audioVerified:Int,val audioFailures:Int,
    val transcripts:Int,val transcriptFailures:Int,val intents:Int,val intentFailures:Int,
    val queueState:QueueState,val fullAudio:Boolean,val metadataFailures:Int=0){
    enum class QueueState{ABSENT,VALID,UNAVAILABLE}
}
