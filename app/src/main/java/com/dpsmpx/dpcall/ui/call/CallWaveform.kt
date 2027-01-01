// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.audio.CallWaves
import com.dpsmpx.dpcall.audio.WaveformStop
import com.dpsmpx.dpcall.ui.LiveWaveform
import com.dpsmpx.dpcall.webrtc.AudioRoute

/** Consent lasts only for this call. Never silently switch from the peer to the microphone. */
@Composable
internal fun CallWaveform(waves: CallWaves, paused: Boolean = false,
                          muted: Boolean = false, remoteMuted: Boolean = false,
                          route: AudioRoute? = null) {
    var enabled by remember(waves) { mutableStateOf(false) }
    var mic by remember(waves) { mutableStateOf(waves.incoming == null) }
    var failure by remember(waves) { mutableStateOf<WaveformStop?>(null) }
    val selected = (if (mic) waves.microphone else waves.incoming) ?: return
    if (!enabled) {
        TextButton(onClick = { enabled = true; failure = null }, enabled = !paused) {
            Icon(Icons.Default.GraphicEq, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.home_wave_live))
        }
        failure?.let {
            Text(stringResource(if (it == WaveformStop.SLOW) R.string.home_wave_slow else R.string.call_wave_lost),
                style = MaterialTheme.typography.bodySmall)
        }
    } else {
        Row(Modifier.widthIn(max = 350.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (waves.incoming != null) IconToggleButton(!mic, onCheckedChange = { mic = false }) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.wave_incoming))
            }
            if (waves.microphone != null) IconToggleButton(mic, onCheckedChange = { mic = true }) {
                Icon(Icons.Default.Mic, stringResource(R.string.wave_outgoing))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val blocked = paused || (if (mic) muted else remoteMuted)
                if (!blocked) Box(Modifier.fillMaxWidth().height(30.dp)) {
                    key(route) {
                        LiveWaveform(selected, stopped = {
                            // Mute and hold can reach the processor before the next Compose frame.
                            if (selected.audible) {
                                enabled = false
                                failure = it
                            }
                        }, stream = selected::stream)
                    }
                }
                Text(stringResource(when {
                    blocked -> R.string.wave_paused
                    mic -> R.string.microphone
                    else -> R.string.sound_incoming
                }), style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { enabled = false }) {
                Icon(Icons.Default.Close, stringResource(R.string.wave_close))
            }
        }
    }
}
