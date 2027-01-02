// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.RnnoisePreview
import com.dpsmpx.dpcall.webrtc.RnnoiseWeights
import com.dpsmpx.dpcall.webrtc.SoundChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val NoiseLevel.archiveLabel get() = when (this) {
    NoiseLevel.OFF -> R.string.sound_noise_off
    NoiseLevel.LIGHT -> R.string.sound_noise_light
    NoiseLevel.STRONG -> R.string.sound_noise_strong
    NoiseLevel.RNNOISE -> R.string.rn_option
}

@Composable
internal fun ArchiveSoundPicker(channel: SoundChannel, playback: Boolean, enabled: Boolean,
                               apply: (SoundChannel) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(if (playback) R.string.archive_filter_playback else R.string.archive_filter_asr)
    val mode = if (channel.noise == NoiseLevel.OFF && playback && !channel.levelVoice)
        stringResource(R.string.sound_original) else stringResource(channel.noise.archiveLabel)
    val leveling = if (channel.levelVoice) " · " + stringResource(R.string.archive_filter_leveled) else ""
    TextButton(onClick = { open = true }, enabled = enabled) { Text("$title · $mode$leveling") }
    if (!open) return
    var draft by remember(channel) { mutableStateOf(channel) }
    val context = LocalContext.current.applicationContext
    var available by remember(context) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(context) {
        available = withContext(Dispatchers.IO) {
            RnnoisePreview.supported && runCatching { RnnoiseWeights(context.noBackupFilesDir).present() }.getOrDefault(false)
        }
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest = { open = false }, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(if (playback) R.string.archive_filter_help else R.string.archive_filter_asr_help))
            Column(Modifier.selectableGroup()) {
                for (noise in NoiseLevel.entries) {
                    val allowed = noise != NoiseLevel.RNNOISE || available == true
                    val chosen = noise == draft.noise
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(chosen, enabled = allowed, role = Role.RadioButton,
                            onClick = { draft = draft.copy(noise = noise) }),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(chosen, null, enabled = allowed)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(noise.archiveLabel))
                    }
                }
            }
            if (available == false) Text(stringResource(R.string.archive_filter_model),
                style = MaterialTheme.typography.bodySmall)
            if (playback) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(draft.levelVoice, role = Role.Checkbox,
                    onValueChange = { draft = draft.copy(levelVoice = it) }),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(draft.levelVoice, null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.sound_level))
            }
        }
    }, confirmButton = {
        TextButton(enabled = enabled && (!draft.neural || available == true),
            onClick = { open = false; apply(draft) }) { Text(stringResource(R.string.sound_apply)) }
    }, dismissButton = {
        TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) }
    })
}
