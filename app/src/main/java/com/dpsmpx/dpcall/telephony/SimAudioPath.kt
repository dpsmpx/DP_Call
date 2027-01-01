// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.webrtc.*
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** An audio lease belongs to one active cellular call and one stable local route. */
internal data class SimTarget(val owner: UUID, val id: UUID, val route: String, val kind: ManagedAudioKind)

internal fun simTarget(state: ManagedCallUiSnapshot, idle: Boolean): SimTarget? {
    val call = state.calls.singleOrNull() ?: return null
    if (!idle || call.phase != ManagedCallPhase.ACTIVE || call.conference || call.hasParent ||
        call.pendingCommand != null || call.number.isNullOrBlank() || call.participantCount > 0) return null
    val audio = state.audio
    if (audio.muted != false || audio.pendingMute != null || audio.pendingRouteId != null) return null
    val route = audio.available.singleOrNull { it.id == audio.currentId } ?: return null
    if (route.kind != ManagedAudioKind.EARPIECE && route.kind != ManagedAudioKind.SPEAKER) return null
    return SimTarget(state.owner ?: return null, call.id, route.id, route.kind)
}

internal enum class OemVoice(val key: String, val off: String, val on: String) {
    FLUENCE("fluence", "none", "dualmic"), HD("hd_voice", "false", "true");
    fun read(value: String?): Boolean? = when (value?.trim()) {
        "$key=$off" -> false
        "$key=$on" -> true
        else -> null
    }
}

/** Only opt into features that were off. Do not disable pre-existing or changed effects.
 * The HAL echo confirms the setting, never the codec or the acoustic result. */
internal class OemLease(private val read: (OemVoice) -> Boolean?, private val write: (String) -> Unit) {
    private val owned = mutableListOf<OemVoice>()
    fun enable(features: Set<OemVoice>, valid: () -> Boolean): Boolean {
        require(features.isNotEmpty())
        for (f in features) {
            if (!valid()) return false
            when (read(f)) {
                null -> return false
                true -> continue
                false -> {
                    if (!valid()) return false
                    owned += f
                    write("${f.key}=${f.on}")
                    if (read(f) != true) return false
                }
            }
        }
        return valid()
    }
    fun restore(): Boolean {
        var ok = true
        for (f in owned.asReversed()) {
            try {
                when (read(f)) {
                    true -> {
                        write("${f.key}=${f.off}")
                        if (read(f) != false) ok = false
                    }
                    null -> ok = false
                    false -> Unit
                }
            } catch (_: Exception) { ok = false }
        }
        owned.clear()
        return ok
    }
}

internal const val SIM_RX = 1
internal const val SIM_TX = 2
internal fun CallSound.simMask(): Int =
    (if (incoming.noise != NoiseLevel.OFF || incoming.levelVoice) SIM_RX else 0) or
        (if (microphone.noise != NoiseLevel.OFF || microphone.levelVoice) SIM_TX else 0)

/** HPCM supplies 20 ms of signed mono 16 kHz per direction. No WebRTC NS in the SIM
 * path, so Light uses the speech gate in both directions. No shared filter history. */
internal class SimFrames(sound: CallSound, private val model: NeuralSession?) {
    val mask = sound.simMask()
    val waves = com.dpsmpx.dpcall.audio.CallWaves(mask and SIM_RX != 0, mask and SIM_TX != 0)
    private val frame = ByteBuffer.allocateDirect(640).order(ByteOrder.nativeOrder())
    private val channels = arrayOf(sound.incoming, sound.microphone)
    private val filters = Array(2) { i ->
        CallSoundProcessor(false).apply {
            initialize(16000, 1)
            configure(channels[i], if (i == 0) model?.incoming else model?.microphone,
                if (i == 0) waves.incoming else waves.microphone)
        }
    }
    private val budget = FrameBudget()
    val packet = ByteArray(1 + Integer.bitCount(mask) * 640)
    private val samples = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
    val processed get() = budget.frames
    fun process(): NeuralStatus? {
        require(mask != 0 && packet[0].toInt() == mask)
        val start = System.nanoTime()
        var pos = 1
        for (i in 0..1) if (mask and (1 shl i) != 0) {
            repeat(2) {
                for (j in 0 until 160) frame.putFloat(j*4, samples.getShort(pos+j*2).toFloat())
                filters[i].process(1,160,frame)
                for (j in 0 until 160) samples.putShort(pos+j*2,
                    frame.getFloat(j*4).toInt().coerceIn(-32768,32767).toShort())
                pos += 320
            }
        }
        budget.complete((System.nanoTime() - start) / 2)
        return budget.failure ?: model?.microphone?.budget?.failure ?: model?.incoming?.budget?.failure
    }
    fun clear() {
        waves.close()
        packet.fill(0)
        for (j in 0 until 160) frame.putFloat(j*4,0f)
        model?.retire()
    }
}

internal fun simCommand(path: String, root: Boolean): List<String> {
    // Only the package manager's immutable installed executable. Never interpolate
    // external storage, caller data, preferences, PCM indices or model paths.
    require(Regex("/data/app/(?:[A-Za-z0-9._~+=-]+/)+lib/arm(?:64)?/libdpcall_sim[.]so").matches(path))
    require(!path.contains("/../") && !path.contains("/./"))
    return if (root) listOf("su","-c","exec $path") else listOf(path)
}

internal class SimPort(directory: String, root: Boolean) : AutoCloseable {
    private val child = ProcessBuilder(simCommand(File(directory, "libdpcall_sim.so").absolutePath,root))
        .redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
    private val source = DataInputStream(child.inputStream)
    private val sink = child.outputStream
    var unavailable = 0
        private set
    fun hello(): Int {
        if (source.readUnsignedByte() != 'D'.code) throw IOException()
        val mask = source.readUnsignedByte()
        if (mask !in 0..3) throw IOException()
        if (mask == 0) unavailable = source.readUnsignedByte()
        return mask
    }
    fun stream(frames: SimFrames, valid: () -> Boolean, active: () -> Unit): NeuralStatus {
        if (!valid()) return NeuralStatus.OFF
        sink.write(frames.mask)
        sink.flush()
        while (valid()) {
            source.readFully(frames.packet)
            if (!valid()) break
            frames.process()?.let { return it }
            if (!valid()) break
            sink.write(frames.packet)
            sink.flush()
            // A subsequent request confirms the preceding response was accepted.
            if (frames.processed == 5L) active()
        }
        return NeuralStatus.OFF
    }
    override fun close() {
        runCatching { child.destroyForcibly() }
        runCatching { sink.close() }
        runCatching { source.close() }
    }
}
