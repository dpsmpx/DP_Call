// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** In-memory packet counters, not sample counts or audio quality measurements. */
data class RecordingDiagnostics(val elapsedMs:Long,val localPackets:Long,val remotePackets:Long,val droppedPackets:Long){
    init{require(elapsedMs>=0 && localPackets>=0 && remotePackets>=0 && droppedPackets>=0)}
}
