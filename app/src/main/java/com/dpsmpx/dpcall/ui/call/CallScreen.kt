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

@Composable
fun CallScreen(state: CallUiState, onAccept: () -> Unit, onMinimize: () -> Unit) {
    val finished = state.state == CallState.ENDED || state.state == CallState.FAILED

    // «Назад» во время звонка сворачивает приложение — звонок продолжается.
    BackHandler { if (finished) CallManager.dismiss() else onMinimize() }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TopBar(state, finished, onMinimize)

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(24.dp))
                PulsingAvatar(
                    name = state.contactName.ifBlank { "?" },
                    seed = state.contactCode,
                    pulsing = state.state == CallState.RINGING || state.state == CallState.CONNECTING ||
                        state.isReconnecting ||
                        (state.state == CallState.WAITING_FOR_ANSWER && state.viaRelay && !state.peerUnreachable)
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    state.contactName.ifBlank { stringResource(R.string.call) },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!state.isKnownContact && state.contactCode.isNotBlank()) {
                    Text(
                        state.contactCode.take(5) + " … " + state.contactCode.takeLast(5),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                StatusLine(state)
                if (state.state == CallState.CONNECTED) {
                    Spacer(Modifier.height(8.dp))
                    val recording = state.remoteRecording
                    Text(
                        stringResource(when (recording) {
                            RecordingPresence.ACTIVE -> R.string.remote_recording_active
                            RecordingPresence.PAUSED -> R.string.remote_recording_paused
                            RecordingPresence.INACTIVE -> R.string.remote_recording_inactive
                            RecordingPresence.UNKNOWN -> R.string.remote_recording_unknown
                        }),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (recording == RecordingPresence.ACTIVE) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                if (state.state == CallState.CONNECTED) {
                    state.incomingConsent.requestId?.let { requestId ->
                        AlertDialog(
                            onDismissRequest = { CallManager.decideIncomingRecording(requestId, false) },
                            title = { Text(stringResource(R.string.recording_consent_request)) },
                            text = { Text(stringResource(R.string.recording_consent_notice)) },
                            confirmButton = { TextButton(onClick = { CallManager.decideIncomingRecording(requestId, true) }) {
                                Text(stringResource(R.string.recording_consent_allow))
                            } },
                            dismissButton = { TextButton(onClick = { CallManager.decideIncomingRecording(requestId, false) }) {
                                Text(stringResource(R.string.recording_consent_deny))
                            } }
                        )
                    }
                    if (state.incomingConsent.granted) {
                        Text(stringResource(R.string.recording_consent_granted), textAlign = TextAlign.Center)
                        TextButton(onClick = CallManager::revokeIncomingRecording) {
                            Text(stringResource(R.string.recording_consent_revoke))
                        }
                    }
                    LocalRecordingControls(state)
                }
                if(finished)state.localRecording.label()?.let{
                    Text(stringResource(it),style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
                }
                if (!state.isKnownContact && CodeValidator.isValid(state.contactCode)) {
                    AddUnknownContact(state.contactCode)
                }
                Spacer(Modifier.height(24.dp))

                when (state.state) {
                    CallState.WAITING_FOR_ANSWER -> state.signalToCopy?.let { signal ->
                        // SMS ходит и тогда, когда мобильный интернет ограничен: собеседник хотя бы
                        // узнает, что ему звонят, и откроет приложение там, где есть связь.
                        if (state.peerUnreachable || state.slowToReach) {
                            SmsNudgeButton()
                            Spacer(Modifier.height(12.dp))
                        }
                        ManualFallback(
                            automatic = state.viaRelay && !state.peerUnreachable,
                            label = stringResource(R.string.send_invite_manually),
                            hint = when {
                                state.peerUnreachable -> stringResource(R.string.peer_offline_hint)
                                state.slowToReach -> stringResource(R.string.slow_to_reach_hint)
                                else -> null
                            }
                        ) { OfferExchange(signal) }
                    }
                    CallState.CONNECTING -> state.signalToCopy?.let { signal ->
                        ManualFallback(
                            automatic = state.viaRelay,
                            label = stringResource(R.string.send_answer_manually),
                            hint = null
                        ) { AnswerExchange(signal) }
                    }
                    CallState.FAILED -> state.errorMessage?.let { ErrorCard(it) }
                    else -> {}
                }
                Spacer(Modifier.height(16.dp))
            }

            when {
                state.state == CallState.RINGING -> IncomingControls(onAccept)
                state.state == CallState.FAILED -> {
                    RouteFallbackPanel(state)
                    Button(onClick = { CallManager.dismiss() }, modifier = Modifier.widthIn(min = 200.dp)) {
                        Text(stringResource(R.string.close))
                    }
                }
                state.state == CallState.ENDED -> {}
                else -> InCallControls(state)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
