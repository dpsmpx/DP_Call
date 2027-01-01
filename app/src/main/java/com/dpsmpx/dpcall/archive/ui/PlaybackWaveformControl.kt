// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.audio.WaveformStop
import com.dpsmpx.dpcall.ui.LiveWaveform
import com.dpsmpx.dpcall.archive.platform.streamWaveform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Serialize teardown and reattachment during rapid pause, seek and toggle sequences.
private val effectLease = Mutex()

@Composable
internal fun PlaybackWaveformControl(player: MediaPlayer?, active: Boolean, position: String) = key(player) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        enabled = granted
        message = if (granted) 0 else R.string.home_wave_permission
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(position, Modifier.weight(1f))
        Row(Modifier.heightIn(min = 48.dp).toggleable(enabled, role = Role.Switch) { checked ->
            message = 0
            if (checked && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
                message = R.string.home_wave_permission
            } else enabled = checked
        }, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_wave_live), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(8.dp))
            Switch(checked = enabled, onCheckedChange = null)
        }
    }
    if (message != 0) Text(stringResource(message), style = MaterialTheme.typography.bodySmall)
    if (message == R.string.home_wave_permission) {
        TextButton(onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) }) {
            Text(stringResource(R.string.home_wave_request))
        }
    }
    if (enabled && player != null) {
        Box(Modifier.fillMaxWidth().height(40.dp)) {
            if (!active) {
                Text(stringResource(R.string.home_wave_wait), Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else LiveWaveform(player, stopped = { reason ->
                enabled = false
                message = if (reason == WaveformStop.SLOW) R.string.home_wave_slow else R.string.home_wave_unavailable
            }) { publish ->
                val session = runCatching { player.audioSessionId }.getOrDefault(0)
                withContext(Dispatchers.IO) {
                    effectLease.withLock {
                        streamWaveform(session) { peak ->
                            withContext(Dispatchers.Main.immediate) { publish(peak) }
                        }
                    }
                }
            }
        }
    }
}
