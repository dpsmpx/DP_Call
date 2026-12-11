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

private val AcceptGreen = Color(0xFF2E9E5B)
private val DeclineRed = Color(0xFFD93B3B)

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
                state.state == CallState.FAILED ->
                    Button(onClick = { CallManager.dismiss() }, modifier = Modifier.widthIn(min = 200.dp)) {
                        Text(stringResource(R.string.close))
                    }
                state.state == CallState.ENDED -> {}
                else -> InCallControls(state)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/** Звонок с кода, которого нет в контактах: предлагаем сохранить его под именем. */
@Composable
private fun AddUnknownContact(code: String) {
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
private fun TopBar(state: CallUiState, finished: Boolean, onMinimize: () -> Unit) {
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
        LinkQuality.GOOD -> stringResource(R.string.quality_good) to AcceptGreen
        LinkQuality.FAIR -> stringResource(R.string.quality_fair) to Color(0xFFE0A100)
        else -> stringResource(R.string.quality_poor) to DeclineRed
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
private fun PulsingAvatar(name: String, seed: String, pulsing: Boolean) {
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
private fun StatusLine(state: CallUiState) {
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
                    else -> stringResource(R.string.hearing_poor) to DeclineRed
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

// ------------------------------------------------------------- обмен кодами

/**
 * Пока вызов доставляется сам (через релеи), ручной обмен кодами спрятан за
 * кнопкой; если автоматическая доставка невозможна — показан сразу.
 */
/** Открывает приложение SMS с готовым текстом; получателя выбирает пользователь. */
@Composable
private fun SmsNudgeButton() {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        val text = context.getString(R.string.sms_nudge_text, UpdateChecker.DIRECT_DOWNLOAD)
        try {
            context.startActivity(
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
                    .putExtra("sms_body", text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            // Нет приложения SMS (планшет) — тот же текст через любой мессенджер.
            shareText(context, text, context.getString(R.string.sms_nudge))
        }
    }) {
        Icon(Icons.Default.Sms, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.sms_nudge))
    }
}

@Composable
private fun ManualFallback(automatic: Boolean, label: String, hint: String?, content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (automatic && !expanded) {
            TextButton(onClick = { expanded = true }) { Text(label) }
        } else {
            content()
        }
    }
}

@Composable
private fun StepCard(number: Int, title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(26.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        number.toString(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SendButtons(signal: String, what: String) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { shareText(context, signal, context.getString(R.string.share_to_peer)) }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.send), maxLines = 1)
        }
        FilledTonalButton(
            onClick = {
                copyToClipboard(context, signal)
                Toast.makeText(context, context.getString(R.string.copied_what, what), Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.copy), maxLines = 1)
        }
    }
    var confirmSms by remember { mutableStateOf(false) }
    var smsBody by remember { mutableStateOf("") }
    var smsParts by remember { mutableStateOf(0) }
    TextButton(onClick = {
        val current = CallManager.signalForSharing(compact = true) ?: SignalCodec.compact(signal)
        smsBody = context.getString(R.string.sms_signal_body, current)
        smsParts = SmsMessage.calculateLength(smsBody, false)[0]
        confirmSms = true
    }) {
        Icon(Icons.Default.Sms, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.sms_signal_send))
    }
    if (confirmSms) AlertDialog(
        onDismissRequest = { confirmSms = false },
        title = { Text(stringResource(R.string.sms_signal_send)) },
        text = { Text(stringResource(R.string.sms_signal_confirm, smsParts)) },
        confirmButton = {
            TextButton(onClick = {
                confirmSms = false
                try {
                    context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
                        .putExtra("sms_body", smsBody).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    shareText(context, smsBody, context.getString(R.string.sms_signal_send))
                }
            }) { Text(stringResource(R.string.send)) }
        },
        dismissButton = { TextButton(onClick = { confirmSms = false }) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
private fun OfferExchange(signal: String) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit(raw: String) {
        error = when (val result = CallManager.handleSignal(raw)) {
            SignalResult.AnswerApplied, SignalResult.Ignored -> null
            SignalResult.Own -> context.getString(R.string.paste_own_invite)
            SignalResult.Ringing, SignalResult.Busy -> context.getString(R.string.paste_invite_not_answer)
            SignalResult.Unexpected -> context.getString(R.string.answer_not_expected)
            is SignalResult.Invalid -> result.message
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StepCard(1, stringResource(R.string.status_send_invite)) {
            SendButtons(signal, stringResource(R.string.invitation))
        }
        StepCard(2, stringResource(R.string.get_answer)) {
            Text(
                stringResource(R.string.get_answer_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it; error = null },
                label = { Text(stringResource(R.string.peer_answer)) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                trailingIcon = {
                    IconButton(onClick = {
                        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (clip.isNullOrBlank()) {
                            error = context.getString(R.string.clipboard_empty)
                        } else {
                            input = clip
                            submit(clip)
                        }
                    }) { Icon(Icons.Default.ContentPaste, stringResource(R.string.paste)) }
                }
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { submit(input) },
                enabled = input.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.connect)) }
        }
    }
}

@Composable
private fun AnswerExchange(signal: String) {
    StepCard(1, stringResource(R.string.status_send_answer)) {
        SendButtons(signal, stringResource(R.string.answer_noun))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.waiting_peer_apply),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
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
private fun IncomingControls(onAccept: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        RoundAction(Icons.Default.CallEnd, stringResource(R.string.decline), { CallManager.declineIncoming() }, DeclineRed, Color.White, 72.dp)
        RoundAction(Icons.Default.Call, stringResource(R.string.accept), onAccept, AcceptGreen, Color.White, 72.dp)
    }
}

@Composable
private fun InCallControls(state: CallUiState) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ToggleAction(
                icon = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                label = if (state.isMuted) stringResource(R.string.mic_off) else stringResource(R.string.microphone),
                active = state.isMuted,
                onClick = { CallManager.toggleMute() }
            )
            ToggleAction(
                icon = Icons.Default.GraphicEq,
                label = stringResource(R.string.noise_suppression),
                active = state.noiseSuppression,
                onClick = { CallManager.setNoiseSuppression(!state.noiseSuppression) }
            )
            AudioRouteAction(state)
        }
        Spacer(Modifier.height(28.dp))
        RoundAction(Icons.Default.CallEnd, stringResource(R.string.hang_up), { CallManager.hangup() }, DeclineRed, Color.White, 72.dp)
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

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(MainActivity.CLIP_LABEL, text)
    // В сигнале есть сетевые адреса: просим систему не показывать его в превью буфера.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    cm.setPrimaryClip(clip)
}

@Composable
private fun LocalRecordingControls(state:CallUiState){
    val context=LocalContext.current
    var confirm by remember{mutableStateOf(false)}
    val phase=state.localRecording
    state.recordingDiagnostics?.let{d->
        Text(stringResource(R.string.recording_diagnostics,d.elapsedMs/1000,d.localPackets,d.remotePackets,d.droppedPackets),
            style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
    }
    phase.label()?.let{
        Text(stringResource(it),style=MaterialTheme.typography.bodyMedium,
            color=if(phase==LocalRecordingPhase.ACTIVE)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    when(phase){
        LocalRecordingPhase.WAITING,LocalRecordingPhase.PREPARING,LocalRecordingPhase.ACTIVE->
            OutlinedButton(onClick=CallManager::stopLocalRecording){Text(stringResource(R.string.recording_local_stop))}
        LocalRecordingPhase.AUTH_REQUIRED->Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Button(onClick={
                val token=CallManager.recordingAuthorizationToken()
                if(token!=null)context.startActivity(Intent(context,RecordingAuthorizationActivity::class.java)
                    .putExtra(RecordingAuthorizationActivity.EXTRA_TOKEN,token))
            }){Text(stringResource(R.string.archive_unlock))}
            TextButton(onClick=CallManager::stopLocalRecording){Text(stringResource(R.string.archive_cancel))}
        }
        LocalRecordingPhase.STOPPING->CircularProgressIndicator(Modifier.size(24.dp))
        else->OutlinedButton(enabled=state.recordingAvailable,onClick={confirm=true}){
            Text(stringResource(R.string.recording_local_request))
        }
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},
        title={Text(stringResource(R.string.recording_local_request))},
        text={Text(stringResource(R.string.recording_local_experimental))},
        confirmButton={TextButton(onClick={confirm=false;CallManager.requestLocalRecording()}){
            Text(stringResource(R.string.recording_local_request))}},
        dismissButton={TextButton(onClick={confirm=false}){Text(stringResource(R.string.archive_cancel))}})
}
