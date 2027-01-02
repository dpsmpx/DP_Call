package com.dpsmpx.dpcall.ui.call

import androidx.compose.foundation.layout.PaddingValues
import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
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

// ------------------------------------------------------------- обмен кодами

/**
 * Пока вызов доставляется сам (через релеи), ручной обмен кодами спрятан за
 * кнопкой; если автоматическая доставка невозможна — показан сразу.
 */
/** Открывает приложение SMS с готовым текстом; получателя выбирает пользователь. */
@Composable
internal fun SmsNudgeButton() {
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
internal fun ManualFallback(automatic: Boolean, label: String, hint: String?, content: @Composable () -> Unit) {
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
    ActionFlow {
        val padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
        Button(onClick = { shareText(context, signal, context.getString(R.string.share_to_peer)) }, contentPadding = padding) {
            Icon(Icons.Default.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.send))
        }
        FilledTonalButton(
            onClick = {
                copyToClipboard(context, signal)
                Toast.makeText(context, context.getString(R.string.copied_what, what), Toast.LENGTH_SHORT).show()
            },
            contentPadding = padding
        ) {
            Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.copy))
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
    if (confirmSms) DpDialog(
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
internal fun OfferExchange(signal: String) {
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
internal fun AnswerExchange(signal: String) {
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

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(MainActivity.CLIP_LABEL, text)
    // В сигнале есть сетевые адреса: просим систему не показывать его в превью буфера.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    cm.setPrimaryClip(clip)
}
