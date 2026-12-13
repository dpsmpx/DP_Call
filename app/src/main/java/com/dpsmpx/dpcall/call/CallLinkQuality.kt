package com.dpsmpx.dpcall.call

/** Pure thresholds for the UI indicator; adaptation of Opus remains independent. */
internal object CallLinkQuality {
    fun classify(lossPercent:Double,rttMs:Double?):LinkQuality {
        val rtt=rttMs ?: 0.0
        return when {
            lossPercent > 12 || rtt > 700 -> LinkQuality.POOR
            lossPercent > 4 || rtt > 350 -> LinkQuality.FAIR
            else -> LinkQuality.GOOD
        }
    }
}
