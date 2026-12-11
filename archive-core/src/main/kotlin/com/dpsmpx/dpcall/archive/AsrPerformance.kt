// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Actual mono 16 kHz samples submitted to local ASR and monotonic wall-clock time. */
data class AsrPerformance(val decodedSamples:Long,val processingNanos:Long){
    init{require(decodedSamples>=0&&processingNanos>=0)}
    val audioSeconds:Double get()=decodedSamples/16000.0
    val processingSeconds:Double get()=processingNanos/1e9
    val realTimeFactor:Double? get()=if(decodedSamples==0L||processingNanos==0L)null else processingSeconds/audioSeconds
}
