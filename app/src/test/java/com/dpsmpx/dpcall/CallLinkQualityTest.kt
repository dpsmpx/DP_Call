package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.CallLinkQuality
import com.dpsmpx.dpcall.call.LinkQuality
import org.junit.Assert.assertEquals
import org.junit.Test

class CallLinkQualityTest {
    @Test fun exactGoodLimits() {
        assertEquals(LinkQuality.GOOD, CallLinkQuality.classify(4.0,350.0))
    }
    @Test fun fairLossAndRttIndependently() {
        assertEquals(LinkQuality.FAIR, CallLinkQuality.classify(4.01,0.0))
        assertEquals(LinkQuality.FAIR, CallLinkQuality.classify(0.0,350.01))
    }
    @Test fun exactFairLimits() {
        assertEquals(LinkQuality.FAIR, CallLinkQuality.classify(12.0,700.0))
    }
    @Test fun poorLossAndRttIndependently() {
        assertEquals(LinkQuality.POOR, CallLinkQuality.classify(12.01,0.0))
        assertEquals(LinkQuality.POOR, CallLinkQuality.classify(0.0,700.01))
    }
    @Test fun nullRttKeepsLossBasedClassification() {
        assertEquals(LinkQuality.GOOD, CallLinkQuality.classify(0.0,null))
        assertEquals(LinkQuality.FAIR, CallLinkQuality.classify(5.0,null))
        assertEquals(LinkQuality.POOR, CallLinkQuality.classify(13.0,null))
    }
}
