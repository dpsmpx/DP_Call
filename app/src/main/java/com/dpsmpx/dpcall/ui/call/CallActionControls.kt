package com.dpsmpx.dpcall.ui.call

import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.webrtc.AudioRoute
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.CallState

// ------------------------------------------------------------------ кнопки

@Composable
private fun ToggleAction(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    PhoneAction(icon, label, onClick, selected = active, modifier = Modifier.widthIn(max = 92.dp))
}

@Composable
internal fun InCallControls(state: CallUiState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ToggleAction(
                icon = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                label = if (state.isMuted) stringResource(R.string.mic_off) else stringResource(R.string.microphone),
                active = state.isMuted,
                onClick = { CallManager.toggleMute() }
            )
            if (state.state == CallState.CONNECTED) {
                val generation = CallManager.generation
                var editing by remember(generation) { mutableStateOf(false) }
                ToggleAction(
                    icon = Icons.Default.GraphicEq,
                    label = stringResource(R.string.sound_active, activeSoundName(state)),
                    active = state.sound != CallSound.ORIGINAL,
                    onClick = { editing = true }
                )
                if (editing) CallSoundEditor(state.sound, onDismiss = { editing = false },
                    onApply = { next, _ ->
                        CallManager.changeSound(next, generation, inCall = true).also { if (it) editing = false }
                    })
            }
            AudioRouteAction(state)
        }
        Spacer(Modifier.height(16.dp))
        PhoneAction(Icons.Default.CallEnd, stringResource(R.string.hang_up), { CallManager.hangup() }, color = EndColor, large = true)
    }
}

private fun routeIcon(route: AudioRoute): ImageVector = when (route) {
    AudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
    AudioRoute.BLUETOOTH -> Icons.Default.Bluetooth
    AudioRoute.WIRED_HEADSET -> Icons.Default.Headset
    AudioRoute.EARPIECE -> Icons.Default.PhoneInTalk
}

@Composable
private fun routeLabel(route: AudioRoute): String = when (route) {
    AudioRoute.SPEAKER -> stringResource(R.string.route_speaker)
    AudioRoute.BLUETOOTH -> "Bluetooth"
    AudioRoute.WIRED_HEADSET -> stringResource(R.string.route_headset)
    AudioRoute.EARPIECE -> stringResource(R.string.route_earpiece)
}

/** Две цели — простой переключатель динамика; больше (есть Bluetooth) — меню выбора. */
@Composable
private fun AudioRouteAction(state: CallUiState) {
    var menuOpen by remember { mutableStateOf(false) }
    val routes = state.availableRoutes
    Box {
        if (routes.size > 2) {
            ToggleAction(
                icon = routeIcon(state.audioRoute),
                label = routeLabel(state.audioRoute),
                active = state.audioRoute != AudioRoute.EARPIECE,
                onClick = { menuOpen = true }
            )
        } else {
            ToggleAction(
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                label = stringResource(R.string.route_speaker),
                active = state.audioRoute == AudioRoute.SPEAKER,
                onClick = { CallManager.toggleSpeaker() }
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            routes.forEach { route ->
                DropdownMenuItem(
                    text = {
                        Text(
                            routeLabel(route),
                            fontWeight = if (route == state.audioRoute) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    leadingIcon = { Icon(routeIcon(route), null) },
                    onClick = {
                        menuOpen = false
                        CallManager.setAudioRoute(route)
                    }
                )
            }
        }
    }
}
