// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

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
import androidx.compose.ui.semantics.Role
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
    else -> R.string.sound_custom
})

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
    AlertDialog(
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
                Column(Modifier.selectableGroup()) {
                    for (preset in listOf(CallSound.ORIGINAL, CallSound.LIGHT, CallSound.STRONG)) {
                        SoundOption(soundName(preset), draft == preset) { code = preset.code }
                    }
                }
                Text(stringResource(R.string.sound_explain), style = MaterialTheme.typography.bodySmall)
                if (!review && previewGeneration != null) VoicePreviewPanel(draft, previewGeneration)
                ChannelEditor(stringResource(R.string.microphone), draft.microphone) {
                    code = draft.copy(microphone = it).code
                }
                ChannelEditor(stringResource(R.string.sound_incoming), draft.incoming) {
                    code = draft.copy(incoming = it).code
                }
            }
        },
        confirmButton = {
            Column {
                if (failed) Text(stringResource(R.string.sound_failed), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { failed = !onApply(draft, rating) }) {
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
private fun ChannelEditor(title: String, channel: SoundChannel, change: (SoundChannel) -> Unit) {
    Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.selectableGroup()) {
        for (noise in NoiseLevel.entries) {
            val label = stringResource(when (noise) {
                NoiseLevel.OFF -> R.string.sound_noise_off
                NoiseLevel.LIGHT -> R.string.sound_noise_light
                NoiseLevel.STRONG -> R.string.sound_noise_strong
            })
            SoundOption(label, channel.noise == noise) { change(channel.copy(noise = noise)) }
        }
    }
    SoundCheck(stringResource(R.string.sound_level), channel.levelVoice) {
        change(channel.copy(levelVoice = it))
    }
}

@Composable
private fun SoundOption(label: String, selected: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .selectable(selected, role = Role.RadioButton, onClick = click),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun SoundCheck(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
