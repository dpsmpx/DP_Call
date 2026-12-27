package com.dpsmpx.dpcall.ui.call

import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.update.UpdateChecker
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.OutlinedButton
import android.net.Uri
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.archive.RecordingPresence
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.LocalRecordingPhase
import com.dpsmpx.dpcall.call.label
import com.dpsmpx.dpcall.archive.ui.RecordingAuthorizationActivity
import com.dpsmpx.dpcall.signaling.SignalCodec
import android.telephony.SmsMessage
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.util.CodeValidator
import kotlinx.coroutines.launch
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.call.LinkQuality
import com.dpsmpx.dpcall.webrtc.HearQuality
import com.dpsmpx.dpcall.call.SignalResult
import com.dpsmpx.dpcall.ui.MainActivity
import com.dpsmpx.dpcall.ui.components.Avatar
import com.dpsmpx.dpcall.ui.components.shareText
import com.dpsmpx.dpcall.webrtc.AudioRoute
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ кнопки

@Composable
private fun RoundAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    container: Color,
    content: Color,
    size: Dp = 60.dp
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(112.dp)) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(size),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content)
        ) {
            Icon(icon, label, Modifier.size(size * 0.44f))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun ToggleAction(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    RoundAction(
        icon = icon,
        label = label,
        onClick = onClick,
        container = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        content = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    )
}

@Composable
internal fun IncomingControls(onAccept: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        RoundAction(Icons.Default.CallEnd, stringResource(R.string.decline), { CallManager.declineIncoming() }, CallDeclineRed, Color.White, 72.dp)
        RoundAction(Icons.Default.Call, stringResource(R.string.accept), onAccept, CallAcceptGreen, Color.White, 72.dp)
    }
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
                    label = stringResource(R.string.sound_active, soundName(state.sound)),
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
        Spacer(Modifier.height(28.dp))
        RoundAction(Icons.Default.CallEnd, stringResource(R.string.hang_up), { CallManager.hangup() }, CallDeclineRed, Color.White, 72.dp)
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
