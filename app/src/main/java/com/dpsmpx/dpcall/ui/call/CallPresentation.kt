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
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.delay

internal val CallAcceptGreen = Color(0xFF2E9E5B)
internal val CallDeclineRed = Color(0xFFD93B3B)

/** Звонок с кода, которого нет в контактах: предлагаем сохранить его под именем. */
@Composable
internal fun AddUnknownContact(code: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    TextButton(onClick = { dialog = true }) {
        Icon(Icons.Default.PersonAdd, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.add_to_contacts))
    }
    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text(stringResource(R.string.new_contact)) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val contact = Contact(code = code, name = name.trim())
                        dialog = false
                        // Имя на экране обновится само: CallManager следит за списком контактов.
                        scope.launch { ContactsRepository(context.applicationContext).add(contact) }
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.add)) }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
internal fun TopBar(state: CallUiState, finished: Boolean, onMinimize: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!finished) {
            IconButton(onClick = onMinimize) {
                Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.minimize))
            }
        }
        Spacer(Modifier.weight(1f))
        if (state.state == CallState.CONNECTED && state.quality != LinkQuality.UNKNOWN) {
            QualityChip(state.quality)
        }
    }
}

@Composable
private fun QualityChip(quality: LinkQuality) {
    val (label, color) = when (quality) {
        LinkQuality.GOOD -> stringResource(R.string.quality_good) to CallAcceptGreen
        LinkQuality.FAIR -> stringResource(R.string.quality_fair) to Color(0xFFE0A100)
        else -> stringResource(R.string.quality_poor) to CallDeclineRed
    }
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.14f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.SignalCellularAlt, null, Modifier.size(16.dp), tint = color)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

@Composable
internal fun PulsingAvatar(name: String, seed: String, pulsing: Boolean) {
    val size = 128.dp
    Box(Modifier.size(size * 1.5f), contentAlignment = Alignment.Center) {
        if (pulsing) {
            val transition = rememberInfiniteTransition(label = "pulse")
            listOf(0, 900).forEach { offset ->
                val progress by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1800, delayMillis = offset, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "ring$offset"
                )
                Box(
                    Modifier
                        .size(size)
                        .scale(1f + 0.45f * progress)
                        .alpha(0.28f * (1f - progress))
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        Avatar(name = name, seed = seed, size = size)
    }
}

@Composable
internal fun StatusLine(state: CallUiState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (state.state) {
        CallState.CONNECTED -> {
            CallTimer(state.connectedAt)
            val note = when {
                state.isOnHold -> stringResource(R.string.on_hold)
                state.isReconnecting -> stringResource(R.string.status_reconnecting)
                state.isRemoteMuted -> stringResource(R.string.peer_muted)
                state.isMuted -> stringResource(R.string.you_muted)
                else -> null
            }
            AnimatedVisibility(visible = note != null) {
                Text(
                    note.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.isReconnecting) MaterialTheme.colorScheme.error else muted,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            // Слышимость имеет смысл, только пока собеседник говорит в обычном режиме.
            val hearing = state.hearing.takeIf {
                note == null && it != HearQuality.UNKNOWN
            }
            AnimatedVisibility(visible = hearing != null) {
                val (text, color) = when (hearing) {
                    HearQuality.GOOD -> stringResource(R.string.hearing_good) to muted
                    HearQuality.FAIR -> stringResource(R.string.hearing_fair) to Color(0xFFE0A100)
                    else -> stringResource(R.string.hearing_poor) to CallDeclineRed
                }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.padding(top = 6.dp))
            }
        }
        CallState.ENDED -> {
            Text(state.statusMessage.ifBlank { stringResource(R.string.call_ended) }, style = MaterialTheme.typography.titleMedium, color = muted)
            if (state.durationSec > 0) {
                Text(formatDuration(state.durationSec), style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }
        CallState.CREATING_OFFER, CallState.CREATING_ANSWER -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(state.statusMessage.ifBlank { stringResource(R.string.preparing) }, style = MaterialTheme.typography.titleMedium, color = muted)
            }
        }
        CallState.RINGING -> Text(stringResource(R.string.incoming_call_dpcall), style = MaterialTheme.typography.titleMedium, color = muted)
        CallState.FAILED -> Text(
            state.statusMessage.ifBlank { stringResource(R.string.error) },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error
        )
        else -> Text(
            when {
                state.state == CallState.CONNECTING && (state.signalToCopy == null || state.viaRelay) -> stringResource(R.string.status_connecting)
                state.state == CallState.WAITING_FOR_ANSWER && state.viaRelay -> state.statusMessage.ifBlank { stringResource(R.string.status_calling) }
                state.isIncoming -> stringResource(R.string.incoming_call)
                else -> stringResource(R.string.outgoing_call)
            },
            style = MaterialTheme.typography.titleMedium,
            color = muted
        )
    }
}

@Composable
private fun CallTimer(connectedAt: Long) {
    var seconds by remember(connectedAt) {
        mutableLongStateOf(((SystemClock.elapsedRealtime() - connectedAt) / 1000).coerceAtLeast(0))
    }
    LaunchedEffect(connectedAt) {
        while (true) {
            seconds = ((SystemClock.elapsedRealtime() - connectedAt) / 1000).coerceAtLeast(0)
            delay(500)
        }
    }
    Text(
        formatDuration(seconds),
        style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
internal fun ErrorCard(message: String) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Text(
            message,
            Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
