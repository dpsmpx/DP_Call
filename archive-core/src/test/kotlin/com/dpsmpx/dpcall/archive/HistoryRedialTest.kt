// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class HistoryRedialTest{
    private val sys=SystemCallEntry(1,100,10,SystemCallKind.INCOMING,"+79001")
    private val peer=PeerHistoryEntry("A".repeat(52),"Name",true,PeerHistoryOutcome.ANSWERED,100,10)
    private fun valid(code:String)=code==peer.code
    @Test fun ordinaryNumberExact(){assertEquals("+79001",HistoryRedial.number(sys))}
    @Test fun hiddenNumberRejected(){assertNull(HistoryRedial.number(sys.copy(number=null)))}
    @Test fun exactSystemSnapshot(){assertEquals(sys.number,HistoryRedial.systemTarget(sys,listOf(sys)))}
    @Test fun missingSystemRowRejected(){assertNull(HistoryRedial.systemTarget(sys,emptyList()))}
    @Test fun reusedProviderIdRejected(){assertNull(HistoryRedial.systemTarget(sys,listOf(sys.copy(startedAtMs=101))))}
    @Test fun changedSystemPayloadRejected(){assertNull(HistoryRedial.systemTarget(sys,listOf(sys.copy(durationSec=11))));assertNull(HistoryRedial.systemTarget(sys,listOf(sys.copy(number="9002"))))}
    @Test fun duplicateSystemKeyRejected(){assertNull(HistoryRedial.systemTarget(sys,listOf(sys,sys)))}
    @Test fun validPeerExact(){assertEquals(peer.code,HistoryRedial.peerTarget(peer,listOf(peer),::valid))}
    @Test fun legacyAndMalformedPeerRejected(){for(code in listOf("A".repeat(26),"A".repeat(51),"A".repeat(51)+"!"))assertNull(HistoryRedial.peerCode(peer.copy(code=code)){true})}
    @Test fun verifierMustApprove(){assertNull(HistoryRedial.peerCode(peer){false})}
    @Test fun missingOrChangedPeerRejected(){assertNull(HistoryRedial.peerTarget(peer,emptyList(),::valid));assertNull(HistoryRedial.peerTarget(peer,listOf(peer.copy(name="Different")),::valid))}
    @Test fun identicalLegacyRowsSameInertTarget(){assertEquals(peer.code,HistoryRedial.peerTarget(peer,listOf(peer,peer),::valid))}
    @Test fun oversizedSnapshotsRejected(){assertNull(HistoryRedial.systemTarget(sys,List(SystemCallHistory.MAX_ENTRIES+1){sys}));assertNull(HistoryRedial.peerTarget(peer,List(ArchivedPeerHistory.MAX_VIEW+1){peer},::valid))}
    @Test fun everyGateRequired(){
        for(mask in 0..63){
            assertEquals(mask==55,HistoryRedial.canOpen(mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0,mask and 16!=0,mask and 32!=0))
        }
    }
}
