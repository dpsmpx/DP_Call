package com.dpsmpx.dpcall.ui.call

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.archive.RecordingPresence
import com.dpsmpx.dpcall.audio.CallWaves
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.label
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.webrtc.CallState

@Composable
internal fun CallScreen(state: CallUiState, onAccept: () -> Unit, onMinimize: () -> Unit,
                        waves: CallWaves? = CallManager.pcm?.waves) {
    val finished = state.state == CallState.ENDED || state.state == CallState.FAILED

    // «Назад» во время звонка сворачивает приложение — звонок продолжается.
    BackHandler { if (finished) CallManager.dismiss() else onMinimize() }

    if (state.state == CallState.RINGING) {
        IncomingPage(state.contactName.ifBlank { stringResource(R.string.unknown_caller) },
            state.contactCode.takeIf { !state.isKnownContact && it.isNotBlank() }?.let { it.take(5) + " … " + it.takeLast(5) },
            sim = false, minimize = onMinimize, answer = onAccept, reject = { CallManager.declineIncoming() })
        return
    }

    PhoneStage("DP Call", onMinimize, header = {
        TopBar(state, finished, onMinimize)
    }, controls = {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                state.state == CallState.FAILED -> {
                    RouteFallbackPanel(state)
                    Button(onClick = { CallManager.dismiss() }, modifier = Modifier.widthIn(min = 200.dp)) {
                        Text(stringResource(R.string.close))
                    }
                }
                state.state == CallState.ENDED -> {}
                else -> {
                    if (state.state == CallState.CONNECTED) LiveSoundStatus(state)
                    InCallControls(state)
                }
            }
        }
    }) { compact ->
        if (compact || state.state == CallState.CONNECTED) PhonePortrait(state.contactName, compact) else PulsingAvatar(
            name = state.contactName.ifBlank { "?" },
            seed = state.contactCode,
            pulsing = state.state == CallState.CONNECTING ||
                state.isReconnecting ||
                (state.state == CallState.WAITING_FOR_ANSWER && state.viaRelay && !state.peerUnreachable)
        )
        Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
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
            waves?.let {
                CallWaveform(it, state.isOnHold || state.isReconnecting, state.isMuted, state.isRemoteMuted,
                    state.audioRoute)
            }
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
                DpDialog(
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
    }
}
