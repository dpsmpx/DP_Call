// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.archive.platform.ArchiveSpeechFilter
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.call.LiveSoundController
import com.dpsmpx.dpcall.webrtc.*
import com.dpsmpx.dpcall.telephony.SimFrames
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

/** Run the same verified Xiph model and JNI used by Android. */
class StreamingRnnoiseTest {
    companion object {
        @JvmField @ClassRule val temp = TemporaryFolder()
        private lateinit var store: RnnoiseWeights
        @JvmStatic @BeforeClass fun install() {
            val archive = System.getenv("DPCALL_RNNOISE_ARCHIVE")
            val lib = System.getenv("DPCALL_RNNOISE_JNI")
            Assume.assumeTrue(archive != null || lib != null)
            System.load(checkNotNull(lib))
            store = RnnoiseWeights(temp.root)
            File(checkNotNull(archive)).inputStream().use { store.install(it, Job()) {} }
        }
    }

    private val frame = ByteBuffer.allocateDirect(480 * 4).order(ByteOrder.nativeOrder())
    private val random = Random(159)

    private fun noise(n: Int = 480) {
        frame.clear()
        for (i in 0 until n) frame.putFloat(i * 4, random.nextInt(-1200, 1201).toFloat())
        frame.limit(4 * n)
    }

    @Test fun realStreamAttenuatesStationaryNoiseAtEverySupportedRate() {
        for (n in listOf(160, 320, 480)) {
            val session = NeuralSession.open(store, CallSound.BALANCED)
            val filter = CallSoundProcessor(true)
            filter.configure(CallSound.BALANCED.microphone, session.microphone)
            filter.initialize(n * 100, 1)
            var power = 0.0
            repeat(80) {
                noise(n)
                filter.process(n / 160, n, frame)
                for (i in 0 until n) {
                    val sample = frame.getFloat(i * 4)
                    assertTrue(sample in -32768f..32767f)
                    power += sample * sample
                }
            }
            assertEquals(NeuralStatus.ACTIVE, session.status(false, false, false))
            assertTrue(power / (n * 80) < 240000)
            assertNull(session.incoming)
            session.retire()
        }
    }

    @Test fun noHistoryAcrossDirectionsMuteResetOrTeardown() {
        val session = NeuralSession.open(store, CallSound.MAXIMUM)
        val mic = session.microphone!!
        val incoming = session.incoming!!
        repeat(6) { noise(); mic.process(frame, 480) }
        fun silence(stream: RnnoiseStream) {
            repeat(4) {
                for (i in 0 until 480) frame.putFloat(i * 4, 0f)
                stream.process(frame, 480)
                for (i in 0 until 480) assertEquals(0f, frame.getFloat(i * 4), 0f)
            }
        }
        silence(incoming)
        mic.enable(false)
        noise()
        val original = frame.getFloat(0)
        mic.process(frame, 480)
        assertEquals(original, frame.getFloat(0), 0f)
        mic.enable(true)
        silence(mic)
        repeat(4) { noise(); incoming.process(frame, 480) }
        incoming.reset()
        silence(incoming)
        session.retire()
        session.retire()
        noise()
        val before = frame.getFloat(0)
        mic.process(frame, 480)
        assertEquals(before, frame.getFloat(0), 0f)
    }

    @Test fun invalidLayoutIsNeverTreatedAsContiguousPcm() {
        for (kind in 0..5) {
            val session = NeuralSession.open(store, CallSound.BALANCED)
            val processor = CallSoundProcessor(true)
            processor.configure(CallSound.BALANCED.microphone, session.microphone)
            processor.initialize(48000, if (kind == 1) 2 else 1)
            noise()
            val original = frame.getFloat(0)
            when (kind) {
                0 -> processor.process(3, 160, frame)
                1 -> processor.process(1, 480, frame)
                2 -> processor.process(1, 480, frame.asReadOnlyBuffer())
                3 -> processor.process(1, 480, frame.apply { limit(4) })
                4 -> processor.process(1, 480, frame.apply { putFloat(200, Float.NaN) })
                else -> processor.process(1, 480, ByteBuffer.allocate(1920))
            }
            assertEquals(original, frame.getFloat(0), 0f)
            assertEquals(NeuralStatus.FORMAT, session.status(false, false, false))
            session.retire()
        }
    }

    @Test fun noFramesTimeoutExcludesHoldAndMute() {
        val session = NeuralSession.open(store, CallSound.BALANCED)
        repeat(30) {
            assertEquals(NeuralStatus.STARTING, session.status(true, false, false))
            assertEquals(NeuralStatus.STARTING, session.status(false, true, false))
        }
        repeat(15) { assertEquals(NeuralStatus.STARTING, session.status(false, false, false)) }
        assertEquals(NeuralStatus.UNAVAILABLE, session.status(false, false, false))
        session.retire()
    }

    @Test fun failedSourceSwapStopsInferenceWithoutClaimingLight() = runBlocking {
        val session = NeuralSession.open(store, CallSound.MAXIMUM)
        val switches = mutableListOf<CallSound>()
        val states = mutableListOf<NeuralStatus>()
        val controller = LiveSoundController()
        controller.start(this, CallSound.MAXIMUM, { CallUiState() }, { false }, { session },
            { sound, _ -> switches.add(sound); sound != CallSound.LIGHT }, { states.add(it) })
        yield()
        session.microphone!!.budget.reject(NeuralStatus.FORMAT)
        withTimeout(3000) { while (states.lastOrNull() != NeuralStatus.SWITCH_FAILED) delay(10) }
        assertEquals(3, switches.size)
        assertFalse(switches.last().webRtcNs)
        assertFalse(switches.last().neural)
        noise()
        val before = frame.getFloat(0)
        session.incoming!!.process(frame, 480)
        assertEquals(before, frame.getFloat(0), 0f)
    }

    @Test fun staleCallAfterLoadingCannotChangeNextCall() = runBlocking {
        val session = NeuralSession.open(store, CallSound.BALANCED)
        var current = true
        val states = mutableListOf<NeuralStatus>()
        LiveSoundController().start(this, CallSound.BALANCED, { if (current) CallUiState() else null },
            { false }, { current = false; session }, { _, _ -> error("stale call") }, { states.add(it) })
        yield()
        assertEquals(listOf(NeuralStatus.LOADING), states)
        noise()
        session.microphone!!.process(frame, 480)
        assertEquals(0L, session.microphone!!.budget.frames)
    }

    @Test fun controllerFallsBackWithoutOverwritingProfileOnHeat() = runBlocking {
        val session = NeuralSession.open(store, CallSound.BALANCED)
        var hot = false
        val switches = mutableListOf<CallSound>()
        val states = mutableListOf<NeuralStatus>()
        val controller = LiveSoundController()
        controller.start(this, CallSound.BALANCED, { CallUiState() }, { hot }, { session },
            { sound, _ -> switches.add(sound); true }, { states.add(it) })
        yield()
        hot = true
        withTimeout(3000) { while (states.lastOrNull() != NeuralStatus.HOT) delay(10) }
        assertEquals(listOf(CallSound.BALANCED, CallSound.LIGHT), switches)
        session.retire()
    }

    @Test fun simDuplexFiltersTwentyMillisecondPacketsWithoutCrosstalk() {
        val model=NeuralSession.open(store,CallSound.MAXIMUM)
        val sim=SimFrames(CallSound.MAXIMUM,model)
        assertEquals(1281,sim.packet.size)
        val bytes=ByteBuffer.wrap(sim.packet).order(ByteOrder.LITTLE_ENDIAN)
        var power=0.0
        repeat(40) {
            sim.packet[0]=3
            for (j in 0 until 320) {
                bytes.putShort(1+j*2,0)
                bytes.putShort(641+j*2,random.nextInt(-1200,1201).toShort())
            }
            assertNull(sim.process())
            for (j in 0 until 320) {
                assertEquals(0,bytes.getShort(1+j*2).toInt())
                val v=bytes.getShort(641+j*2).toDouble()
                power+=v*v
            }
        }
        assertTrue(power/(40*320)<240000)
        assertEquals(80L,model.microphone!!.budget.frames)
        assertEquals(80L,model.incoming!!.budget.frames)
        sim.clear()
        assertTrue(sim.packet.all {it==0.toByte()})
    }

    @Test fun automaticModeSwitchesToLightOnBatterySaverDuringCall() = runBlocking {
        val session = NeuralSession.open(store, CallSound.AUTOMATIC)
        val applied = mutableListOf<CallSound>()
        val states = mutableListOf<NeuralStatus>()
        var saving = false
        try {
            LiveSoundController().start(this, CallSound.AUTOMATIC, { CallUiState() }, { false },
                { session }, { sound, _ -> applied.add(sound); true }, { states.add(it) }, { saving })
            yield()
            saving = true
            withTimeout(3000) { while (states.lastOrNull() != NeuralStatus.POWER_SAVE) delay(10) }
            assertEquals(listOf(CallSound.BALANCED, CallSound.LIGHT), applied)
        } finally { session.retire() }
    }

    @Test fun archiveDrainsNeuralDelayAndPreservesSampleAlignment() {
        val mode = SoundChannel(NoiseLevel.RNNOISE)
        val audio = ShortArray(16000 + 67) { random.nextInt(-5000, 5000).toShort() }
        fun session() = NeuralSession.open(store, CallSound(incoming = mode), realtime = false)
        val raw = session()
        val expected = ShortArray(160 * 103)
        try {
            for (i in expected.indices step 160) {
                frame.clear()
                repeat(160) { frame.putFloat(it * 4, audio.getOrNull(i + it)?.toFloat() ?: 0f) }
                raw.incoming!!.process(frame, 160)
                repeat(160) { expected[i + it] = Math.round(frame.getFloat(it * 4)).toShort() }
            }
        } finally { raw.retire() }
        val real = ShortArray(audio.size)
        var written = 0
        ArchiveSpeechFilter(mode, session(), {}, { samples, count ->
            samples.copyInto(real, written, 0, count)
            written += count
        }).use { filter ->
            for (i in audio.indices step 199) {
                val n = minOf(audio.size - i, 199)
                filter.accept(audio.copyOfRange(i, i + n), n)
            }
            filter.finish()
        }
        assertEquals(audio.size, written)
        assertTrue(real.any { it.toInt() != 0 })
        assertArrayEquals(expected.copyOfRange(340, 340 + written), real)
    }
}
