// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.webrtc.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class SimSoundTest {
    private val call = ManagedCallSnapshot(UUID.randomUUID(),ManagedCallPhase.ACTIVE,"+12025550142")
    private val endpoint = ManagedAudioEndpoint("ear",ManagedAudioKind.EARPIECE)
    private val audio = ManagedAudioSnapshot("ear",listOf(endpoint),false)
    private val snapshot = ManagedCallUiSnapshot(UUID.randomUUID(),listOf(call),audio)

    @Test fun onlyOneActiveCallWithKnownRouteAndMicrophone() {
        assertEquals(call.id,simTarget(snapshot,true)?.id)
        assertNull(simTarget(snapshot,false))
        assertNull(simTarget(snapshot.copy(owner=null),true))
        assertNull(simTarget(snapshot.copy(calls=listOf(call,call)),true))
        for (c in listOf(call.copy(hasParent=true),call.copy(conference=true),call.copy(number=null),
            call.copy(pendingCommand=ManagedCallAction.HOLD)) +
            ManagedCallPhase.entries.filter { it!=ManagedCallPhase.ACTIVE }.map {call.copy(phase=it)}) {
            assertNull(simTarget(snapshot.copy(calls=listOf(c)),true))
        }
        for (route in listOf(audio.copy(muted=true),audio.copy(muted=null),audio.copy(pendingMute=true),
            audio.copy(pendingRouteId="new"),audio.copy(currentId=null),audio.copy(available=emptyList()),
            audio.copy(available=listOf(endpoint.copy(kind=ManagedAudioKind.BLUETOOTH))))) {
            assertNull(simTarget(snapshot.copy(audio=route),true))
        }
    }

    @Test fun fixedInstalledBinaryAndNoRootByDefault() {
        val path="/data/app/~~ab2-/com.dpsmpx.dpcall.debug-xyz==/lib/arm64/libdpcall_sim.so"
        assertEquals(listOf(path),simCommand(path,false))
        assertEquals(listOf("su","-c","exec $path"),simCommand(path,true))
        for (bad in listOf("/sdcard/bin",path+";echo",path.replace("~~ab2-",".."),path.replace("xyz","x y")))
            assertThrows(IllegalArgumentException::class.java){simCommand(bad,true)}
    }

    @Test fun rejectUnverifiedOrAmbiguousHalResponses() {
        val f=OemVoice.FLUENCE
        assertEquals(false,f.read("fluence=none"))
        assertEquals(true,f.read("fluence=dualmic"))
        for (value in listOf(null,"","dualmic","fluence=quadmic","fluence=dualmic;hd_voice=true","fluence=true"))
            assertNull(f.read(value))
        assertEquals(true,OemVoice.HD.read("hd_voice=true"))
    }

    @Test fun rollbackOnRefusedParameterAndLeaveExistingEffectAlone() {
        val writes = mutableListOf<String>()
        val lease = OemLease({it==OemVoice.FLUENCE}) {writes+=it}
        assertFalse(lease.enable(OemVoice.entries.toSet()){true})
        assertTrue(lease.restore())
        assertEquals(listOf("hd_voice=true"),writes)
    }

    @Test fun scopedChangesInReverseOrderAndStaleCallCannotEnable() {
        val writes = mutableListOf<String>()
        val values = mutableMapOf<OemVoice,Boolean>()
        val lease = OemLease({ values[it] ?: false }) { command ->
            writes+=command
            val f=OemVoice.entries.single {command.startsWith(it.key+"=")}
            values[f]=f.read(command)!!
        }
        assertFalse(lease.enable(OemVoice.entries.toSet()){false})
        assertTrue(writes.isEmpty())
        assertTrue(lease.enable(OemVoice.entries.toSet()){true})
        assertTrue(lease.restore())
        assertTrue(lease.restore())
        assertEquals(listOf("fluence=dualmic","hd_voice=true","hd_voice=false","fluence=none"),writes)
    }

    @Test fun failedRestoreIsVisible() {
        var enabled=false
        val lease=OemLease({enabled}) {enabled=true}
        assertTrue(lease.enable(setOf(OemVoice.HD)){true})
        assertFalse(lease.restore())
    }

    @Test fun profileKeysAreUniqueAndRootIsNeverStored() {
        val profiles=(0..3).map { SimProfile.decode(it) } +
            (1..63).map {SimProfile(pcm=CallSound.decode(it,true))}
        assertEquals(67,profiles.map {it.code}.distinct().size)
        for(p in profiles) assertEquals(p,SimProfile.decode(p.code))
        for(code in listOf(-1,4,68,Int.MAX_VALUE)) assertEquals(SimProfile(),SimProfile.decode(code))
    }

    @Test fun reviewIsLimitedToAppliedProfilesAndReportedCapabilities() {
        val hd = SimProfile(setOf(OemVoice.HD))
        val view = SimDisplay(status=SimStatus.OEM, oem=mapOf(OemVoice.HD to false),active=hd)
        assertEquals(listOf(hd,SimProfile()),view.trialFor(call.id)!!.choices)
        assertNull(view.copy(status=SimStatus.FAILED).trialFor(call.id))
        assertNull(view.copy(status=SimStatus.STARTING).trialFor(call.id))
        val duplex = view.copy(status=SimStatus.LIVE,mask=3,root=true,active=SimProfile(pcm=CallSound.LIGHT))
        assertFalse(duplex.trialFor(call.id)!!.choices.any {it.pcm?.neural==true})
        val supported = duplex.copy(installed=true)
        assertTrue(SimProfile(pcm=CallSound.MAXIMUM) in supported.trialFor(call.id)!!.choices)
        assertEquals(supported.trialFor(call.id),supported.copy(root=false).trialFor(call.id))
        val tx = SimProfile(pcm=CallSound(incoming=SoundChannel(NoiseLevel.OFF)))
        assertEquals(listOf(tx,SimProfile(),hd),supported.copy(mask=SIM_TX,active=tx).trialFor(call.id)!!.choices)
    }

    @Test fun singleDirectionMaskAndFraming() {
        val off=SoundChannel(NoiseLevel.OFF)
        val rx=SimFrames(CallSound(microphone=off),null)
        val tx=SimFrames(CallSound(incoming=off),null)
        assertEquals(SIM_RX,rx.mask)
        assertEquals(SIM_TX,tx.mask)
        assertEquals(641,rx.packet.size)
        assertEquals(641,tx.packet.size)
        assertEquals(0,CallSound.ORIGINAL.simMask())
        rx.packet[0]=SIM_TX.toByte()
        assertThrows(IllegalArgumentException::class.java){rx.process()}
        rx.packet[0]=SIM_RX.toByte()
        assertNull(rx.process())
        rx.clear()
        assertTrue(rx.packet.all{it==0.toByte()})
    }
}
