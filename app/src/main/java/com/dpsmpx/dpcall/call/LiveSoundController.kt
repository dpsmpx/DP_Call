// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import android.os.Build
import android.os.PowerManager
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update

/** The peer starts in Light. Only this call and this particular selection can
 * install the prepared session. All changes to the WebRTC source run on Main. */
internal class LiveSoundController {
    private var running: Job? = null

    fun stop() {
        running?.cancel()
        running = null
    }

    fun start(scope: CoroutineScope, sound: CallSound, current: () -> CallUiState?,
              hot: () -> Boolean, prepare: suspend () -> NeuralSession,
              apply: (CallSound, NeuralSession?) -> Boolean, report: (NeuralStatus) -> Unit,
              savingPower: () -> Boolean = { false }) {
        stop()
        if (!sound.neural) return
        fun limit(): NeuralStatus? = when {
            hot() -> NeuralStatus.HOT
            sound.automatic && savingPower() -> NeuralStatus.POWER_SAVE
            else -> null
        }
        running = scope.launch {
            if (current() == null) return@launch
            limit()?.let {
                report(it)
                return@launch
            }
            report(NeuralStatus.LOADING)
            val session = try {
                prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (_: UnsatisfiedLinkError) {
                null
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }
            if (!isActive || current() == null) {
                session?.retire()
                return@launch
            }
            if (session == null) {
                report(NeuralStatus.MODEL)
                return@launch
            }
            val blocked = limit()
            val active = if (sound.automatic) CallSound.BALANCED else sound
            if (blocked != null || !apply(active, session)) {
                session.retire()
                report(blocked ?: NeuralStatus.UNAVAILABLE)
                return@launch
            }

            // The peer owns the session from here until a profile change or teardown.
            var last = NeuralStatus.STARTING
            report(last)
            while (isActive) {
                delay(250)
                val state = current() ?: return@launch
                val next = limit() ?: session.status(state.isMuted, state.isOnHold || state.isReconnecting, false)
                if (next == last) continue
                if (next != NeuralStatus.ACTIVE && next != NeuralStatus.STARTING) {
                    if (apply(CallSound.LIGHT, null)) report(next)
                    else {
                        // Source replacement can fail. Stop inference even then and keep
                        // the existing mic source, including its enabled/muted state.
                        val compatible = CallSound(microphone = SoundChannel(
                            if (sound.webRtcNs) NoiseLevel.LIGHT else NoiseLevel.OFF))
                        apply(compatible, null)
                        session.retire()
                        report(NeuralStatus.SWITCH_FAILED)
                    }
                    return@launch
                }
                report(next)
                last = next
            }
        }
    }
}

internal fun CallManager.startNeuralAudio() {
    val manager = pcm ?: return
    val sound = uiState.value.sound
    if (!sound.neural) return
    val gen = generation
    val power = app.getSystemService(PowerManager::class.java)
    neuralAudio.start(scope, sound, current = {
        uiState.value.takeIf { generation == gen && pcm === manager && it.state == CallState.CONNECTED && it.sound == sound }
    }, hot = {
        Build.VERSION.SDK_INT >= 29 && runCatching {
            val threshold = if (sound.automatic) PowerManager.THERMAL_STATUS_MODERATE else PowerManager.THERMAL_STATUS_SEVERE
            power.currentThermalStatus >= threshold
        }.getOrDefault(false)
    }, prepare = {
        withContext(Dispatchers.IO) {
            check(RnnoisePreview.supported)
            NeuralSession.open(RnnoiseWeights(app.noBackupFilesDir), sound)
        }
    }, apply = manager::applySound, report = { status ->
        _uiState.update { it.copy(neuralStatus = status) }
    }, savingPower = { runCatching { power.isPowerSaveMode }.getOrDefault(true) })
}
