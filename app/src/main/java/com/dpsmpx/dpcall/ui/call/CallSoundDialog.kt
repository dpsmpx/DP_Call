// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import androidx.compose.ui.platform.LocalDensity
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.webrtc.NeuralStatus
import com.dpsmpx.dpcall.webrtc.RnnoiseWeights
import com.dpsmpx.dpcall.webrtc.RnnoisePreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.SoundChannel

@Composable
internal fun soundName(sound: CallSound) = stringResource(when (sound) {
    CallSound.ORIGINAL -> R.string.sound_original
    CallSound.LIGHT -> R.string.sound_light
    CallSound.STRONG -> R.string.sound_strong
    CallSound.BALANCED -> R.string.rn_balanced
    CallSound.AUTOMATIC -> R.string.sound_auto
    CallSound.MAXIMUM -> R.string.rn_maximum
    else -> R.string.sound_custom
})

@Composable
internal fun activeSoundName(state: CallUiState): String = when {
    state.sound.automatic && state.neuralStatus == NeuralStatus.ACTIVE -> soundName(CallSound.BALANCED)
    !state.sound.neural || state.neuralStatus == NeuralStatus.ACTIVE -> soundName(state.sound)
    state.neuralStatus == NeuralStatus.STARTING -> stringResource(R.string.rn_switching)
    state.neuralStatus == NeuralStatus.SWITCH_FAILED -> stringResource(R.string.rn_offline)
    else -> soundName(CallSound.LIGHT)
}

@Composable
internal fun LiveSoundStatus(state: CallUiState) {
    if (!state.sound.neural) return
    val label = when (state.neuralStatus) {
        NeuralStatus.LOADING, NeuralStatus.OFF -> R.string.rn_loading
        NeuralStatus.STARTING -> R.string.rn_starting
        NeuralStatus.ACTIVE -> when {
            state.sound.automatic -> R.string.auto_balanced
            !state.sound.incoming.neural -> R.string.rn_mic
            !state.sound.microphone.neural -> R.string.rn_peer
            else -> R.string.rn_both
        }
        NeuralStatus.POWER_SAVE -> R.string.auto_power
        NeuralStatus.MODEL -> if (state.sound.automatic) R.string.auto_light else R.string.rn_model_error
        NeuralStatus.FORMAT -> R.string.rn_format
        NeuralStatus.OVERLOAD -> R.string.rn_overload
        NeuralStatus.HOT -> R.string.rn_hot
        NeuralStatus.UNAVAILABLE -> R.string.rn_unavailable
        NeuralStatus.SWITCH_FAILED -> R.string.rn_switch_failed
    }
    Text(stringResource(label), Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
internal fun SoundReviewPrompt() {
    val pending by CallManager.pendingSoundReview.collectAsStateWithLifecycle()
    val managed by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
    val trial = pending ?: return
    if (managed.owner != null) return
    key(trial.generation) {
        CallSoundEditor(trial.sound, review = true,
            onDismiss = { CallManager.finishSoundReview(trial, 0, trial.sound) },
            onApply = { next, rating ->
                CallManager.finishSoundReview(trial, rating, next)
                true
            })
    }
}

@Composable
internal fun CallSoundEditor(
    initial: CallSound, review: Boolean = false,
    previewGeneration: Int? = null,
    onDismiss: () -> Unit, onApply: (CallSound, Int) -> Boolean
) {
    var code by rememberSaveable(initial.code) { mutableIntStateOf(initial.code) }
    val draft = CallSound.decode(code, true)
    var rating by rememberSaveable(initial.code) { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val context = LocalContext.current.applicationContext
    var installed by remember { mutableStateOf(false) }
    if (previewGeneration == null) LaunchedEffect(context) {
        installed = withContext(Dispatchers.IO) {
            RnnoisePreview.supported && runCatching { RnnoiseWeights(context.noBackupFilesDir).present() }.getOrDefault(false)
        }
    }
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (review) R.string.sound_review else R.string.sound_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (review) {
                    Text(stringResource(R.string.sound_tried, soundName(initial)))
                    Text(stringResource(R.string.sound_private), style = MaterialTheme.typography.bodySmall)
                    SoundCheck(stringResource(R.string.sound_good), rating == 1) {
                        rating = if (it) 1 else 0
                    }
                    val issues = listOf(R.string.sound_background, R.string.sound_unclear,
                        R.string.sound_distorted, R.string.sound_mic_problem)
                    val flags = (rating - 1).coerceAtLeast(0)
                    issues.forEachIndexed { index, label ->
                        val bit = 1 shl index
                        SoundCheck(stringResource(label), flags and bit != 0) {
                            val updated = flags xor bit
                            rating = if (updated == 0) 0 else updated + 1
                        }
                    }
                    Text(stringResource(R.string.sound_next), style = MaterialTheme.typography.titleMedium)
                }
                Text(stringResource(R.string.sound_active, soundName(draft)))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = if (maxWidth >= 320.dp * LocalDensity.current.fontScale) 2 else 1
                    val presets = listOf(CallSound.ORIGINAL, CallSound.LIGHT, CallSound.STRONG,
                        CallSound.AUTOMATIC, CallSound.BALANCED, CallSound.MAXIMUM)
                    Column(Modifier.selectableGroup()) {
                        for (row in presets.chunked(columns)) Row {
                            for (preset in row) Box(Modifier.weight(1f)) {
                                SoundOption(soundName(preset), draft == preset, preset.automatic || !preset.neural || installed) {
                                    code = preset.code
                                }
                            }
                        }
                    }
                }
                Text(stringResource(when {
                    draft.automatic -> R.string.auto_explain
                    draft.neural -> R.string.rn_modes
                    else -> R.string.sound_explain
                }),
                    style = MaterialTheme.typography.bodySmall)
                Text(stringResource(if (installed) R.string.rn_ready else R.string.rn_required),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                var channels by rememberSaveable { mutableStateOf(false) }
                TextButton(onClick = { channels = !channels }) {
                    Text(stringResource(if (channels) R.string.rn_collapse else R.string.rn_channels))
                }
                if (channels) {
                    ChannelEditor(stringResource(R.string.microphone), draft.microphone, installed) {
                        code = draft.copy(microphone = it, automatic = false).code
                    }
                    ChannelEditor(stringResource(R.string.sound_incoming), draft.incoming, installed) {
                        code = draft.copy(incoming = it, automatic = false).code
                    }
                }
                if (!review && previewGeneration != null) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    VoicePreviewPanel(if (draft.automatic && !installed) CallSound.LIGHT else draft, previewGeneration) { installed = it }
                }
            }
        },
        confirmButton = {
            Column {
                if (failed) Text(stringResource(R.string.sound_failed), color = MaterialTheme.colorScheme.error)
                TextButton(enabled = draft.automatic || !draft.neural || installed, onClick = { failed = !onApply(draft, rating) }) {
                    Text(stringResource(if (review) R.string.sound_save else R.string.sound_apply))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (review) R.string.sound_skip else R.string.cancel))
            }
        }
    )
}

@Composable
internal fun ChannelEditor(title: String, channel: SoundChannel, installed: Boolean, change: (SoundChannel) -> Unit) {
    Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup()) {
        for (noise in NoiseLevel.entries) {
            val label = stringResource(when (noise) {
                NoiseLevel.OFF -> R.string.sound_noise_off
                NoiseLevel.LIGHT -> R.string.sound_noise_light
                NoiseLevel.STRONG -> R.string.sound_noise_strong
                NoiseLevel.RNNOISE -> R.string.rn_option
            })
            SoundOption(label, channel.noise == noise, noise != NoiseLevel.RNNOISE || installed) { change(channel.copy(noise = noise)) }
        }
    }
    SoundCheck(stringResource(R.string.sound_level), channel.levelVoice) {
        change(channel.copy(levelVoice = it))
    }
}

@Composable
internal fun SoundOption(label: String, selected: Boolean, enabled: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = click),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, enabled = enabled, onClick = null)
        Text(label, Modifier.padding(start = 12.dp), color = LocalContentColor.current.copy(alpha = if (enabled) 1f else .55f))
    }
}

@Composable
internal fun SoundCheck(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
