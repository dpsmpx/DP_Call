// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.ui.call.*
import kotlinx.coroutines.delay

/** Commands keep the binding and call that supplied the displayed snapshot. */
@Composable
internal fun ManagedPhone(state: ManagedCallUiSnapshot, call: ManagedCallSnapshot,
                          locked: Boolean, audioAllowed: Boolean, showKeypad: Boolean,
                          generation: Int, minimize: () -> Unit,
                          sim: SimDisplay = SimSound.state.collectAsStateWithLifecycle().value) {
    val owner = state.owner ?: return
    val audio = state.audio
    val name = call.contactName?.takeIf { !locked && call.number != null && it.isNotBlank() }
    val number = call.number?.takeUnless { locked }
    var failed by remember(call.id, call.phase, call.pendingCommand) { mutableStateOf(false) }
    fun dispatch(action: ManagedCallAction, digit: Char? = null) {
        failed = ManagedCallUiBridge.dispatch(owner, call.id, action, digit) != ManagedDispatch.SENT
    }
    val warning = when {
        failed -> stringResource(R.string.managed_command_failed)
        call.commandUnconfirmed -> stringResource(R.string.managed_lifecycle_unconfirmed)
        else -> null
    }
    if (call.phase == ManagedCallPhase.RINGING) {
        IncomingPage(name, number, sim = true, minimize = minimize,
            answer = { dispatch(ManagedCallAction.ANSWER) },
            reject = { dispatch(ManagedCallAction.REJECT) },
            pending = call.pendingCommand != null,
            waiting = ManagedCallPresentation.waiting(call, state.calls), warning = warning)
        return
    }
    val canTone = !locked && call.commandAllowed(ManagedCallAction.DTMF)
    var keypad by remember(call.id, generation, locked) { mutableStateOf(showKeypad && canTone) }
    var routes by remember(call.id, locked) { mutableStateOf(false) }
    var more by remember(call.id, locked) { mutableStateOf(false) }
    val canHold = call.permits(ManagedCallAction.HOLD)
    val canResume = call.permits(ManagedCallAction.RESUME)
    val extended = state.calls.size > 1 || call.conference || call.hasParent ||
        call.conferenceableIds.isNotEmpty() || call.canMergeConference || call.canSwapConference || call.canSeparateConference
    var soundOpen by remember(owner,call.id,locked,call.phase) { mutableStateOf(false) }
    val canEdit = !locked && !extended && call.phase==ManagedCallPhase.ACTIVE && audioAllowed
    val shown = sim.takeIf { it.target?.id==call.id && it.target?.owner==owner } ?: SimDisplay()
    if (soundOpen && canEdit) SimSoundPanel(shown) { soundOpen=false }
    val speaker = audio.available.singleOrNull { it.kind == ManagedAudioKind.SPEAKER }
    val loud = speaker != null && speaker.id == audio.currentId
    val direct = if (loud) audio.available.singleOrNull { it.kind != ManagedAudioKind.SPEAKER } else speaker
    val simple = audio.available.size == 2 && direct != null && speaker != null
    var clock by remember(call.id) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(call.timing, call.phase) {
        if (call.timing.startedAtMs != null && call.timing.endedAtMs == null) {
            while (true) { clock = SystemClock.elapsedRealtime(); delay(1000L) }
        }
    }
    if (routes || more) DpDialog(
        bodyScrolls = true,
        onDismissRequest = { routes = false; more = false },
        title = { Text(stringResource(if (routes) R.string.managed_audio_routes else R.string.managed_calls_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (routes) ManagedAudioControls(audio, audioAllowed,
                    { ManagedCallUiBridge.changeRoute(owner, it) }, { ManagedCallUiBridge.changeMute(owner, it) })
                else for (item in ManagedCallPresentation.ordered(state.calls)) key(owner, item.id) {
                    ManagedCallCard(item, locked, false, generation,
                        { ManagedCallUiBridge.selectAccount(owner, item.id, it) },
                        { ManagedCallUiBridge.conference(owner, item.id, it) }, state.calls) { action, digit ->
                        ManagedCallUiBridge.dispatch(owner, item.id, action, digit)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { routes = false; more = false }) { Text(stringResource(R.string.close)) } })
    PhoneStage("SIM", minimize, controls = {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth()) {
                val muted = audio.muted
                PhoneAction(if (muted == true) Icons.Default.MicOff else Icons.Default.Mic,
                    stringResource(if (muted == true) R.string.mic_off else R.string.microphone),
                    { if (muted != null) failed = ManagedCallUiBridge.changeMute(owner, !muted) != ManagedDispatch.SENT },
                    audioAllowed && muted != null && audio.permitsMute(!muted), muted == true, modifier = Modifier.weight(1f))
                PhoneAction(Icons.Default.Dialpad, stringResource(R.string.phone_keypad),
                    { keypad = !keypad }, canTone, keypad && canTone, modifier = Modifier.weight(1f))
                PhoneAction(if (simple) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.Headset,
                    stringResource(if (simple) R.string.route_speaker else R.string.phone_audio),
                    {
                        if (simple) failed = ManagedCallUiBridge.changeRoute(owner,direct.id) != ManagedDispatch.SENT
                        else routes = true
                    }, audioAllowed && (!simple || audio.permitsRoute(direct.id)), loud, modifier = Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (canHold || canResume) PhoneAction(if (canHold) Icons.Default.Pause else Icons.Default.PlayArrow,
                        stringResource(if (canHold) R.string.managed_hold else R.string.managed_resume),
                        { dispatch(if (canHold) ManagedCallAction.HOLD else ManagedCallAction.RESUME) },
                        if (canHold) call.commandAllowed(ManagedCallAction.HOLD) else ManagedCallPresentation.resumeAllowed(call,state.calls),
                        selected = canResume)
                }
                PhoneAction(Icons.Default.CallEnd, stringResource(R.string.managed_hangup),
                    { dispatch(ManagedCallAction.HANG_UP) }, call.commandAllowed(ManagedCallAction.HANG_UP),
                    color = EndColor, large = true, modifier = Modifier.weight(1f))
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (canEdit) PhoneAction(Icons.Default.Tune, stringResource(R.string.sim_sound), { soundOpen=true },
                        selected=shown.active.code!=0)
                    else if (extended) PhoneAction(Icons.Default.MoreHoriz, stringResource(R.string.phone_more), { more = true })
                }
            }
        }
    }) { compact ->
        if (keypad && canTone) {
            Text(stringResource(R.string.managed_dtmf), style = MaterialTheme.typography.labelLarge)
            for (row in listOf("123","456","789","*0#")) Row(Modifier.widthIn(max = 350.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (digit in row) FilledTonalButton(onClick = { dispatch(ManagedCallAction.DTMF, digit) },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Text(digit.toString(), style = MaterialTheme.typography.titleLarge)
                }
            }
        } else {
            PhonePortrait(name, compact)
            Spacer(Modifier.height(18.dp))
            CallerName(name, number)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(when (call.phase) {
                ManagedCallPhase.DIALING -> R.string.managed_phase_dialing
                ManagedCallPhase.CONNECTING -> R.string.managed_phase_connecting
                ManagedCallPhase.ACTIVE -> R.string.managed_phase_active
                ManagedCallPhase.HOLDING -> R.string.managed_phase_holding
                ManagedCallPhase.DISCONNECTING -> R.string.managed_phase_disconnecting
                ManagedCallPhase.DISCONNECTED -> R.string.managed_phase_disconnected
                ManagedCallPhase.UNKNOWN -> R.string.managed_phase_unavailable
                else -> R.string.managed_phase_new
            }), color = MaterialTheme.colorScheme.primary)
            call.timing.elapsedSeconds(clock)?.let {
                Text(ManagedCallTiming.format(it), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleLarge)
            }
        }
        if (canEdit && !keypad && shown.status == SimStatus.LIVE && shown.target == simTarget(state, true)) {
            shown.waves?.let { CallWaveform(it) }
        }
        if (canEdit && shown.status !in listOf(SimStatus.SYSTEM,SimStatus.NO_PATH,SimStatus.READY,SimStatus.CHECKING))
            Text(simStatus(shown),style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
        val notice = when {
            call.pendingCommand != null -> R.string.managed_lifecycle_pending
            audio.pendingMute != null -> R.string.managed_mute_pending
            audio.pendingRouteId != null -> R.string.managed_route_pending
            audio.routeFailed -> R.string.managed_route_failed
            audio.muteFailed -> R.string.managed_mute_failed
            canResume && !ManagedCallPresentation.resumeAllowed(call, state.calls) -> R.string.managed_resume_hold_first
            else -> null
        }
        if (notice != null) Text(stringResource(notice), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
    }
}
