package com.dpsmpx.dpcall.call

import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.archive.CallCoexistencePolicy
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.DisconnectCause
import android.util.Log
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.data.AppSettings
import com.dpsmpx.dpcall.data.CallLogEntry
import com.dpsmpx.dpcall.data.CallLogRepository
import com.dpsmpx.dpcall.data.CallOutcome
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.data.IdentityRepository
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.signaling.DecodedSignal
import com.dpsmpx.dpcall.signaling.SdpPayload
import com.dpsmpx.dpcall.signaling.SignalCodec
import com.dpsmpx.dpcall.signaling.SignalType
import com.dpsmpx.dpcall.signaling.SignalingHelper
import com.dpsmpx.dpcall.signaling.relay.CallMessage
import com.dpsmpx.dpcall.util.AppLog
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.webrtc.AudioCallManager
import com.dpsmpx.dpcall.webrtc.AudioRoute
import com.dpsmpx.dpcall.webrtc.BitrateController
import com.dpsmpx.dpcall.webrtc.CallState
import com.dpsmpx.dpcall.webrtc.HearQuality
import com.dpsmpx.dpcall.webrtc.HearingEstimate
import com.dpsmpx.dpcall.webrtc.LinkStats
import com.dpsmpx.dpcall.webrtc.PeerConnectionManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import com.dpsmpx.dpcall.archive.RecordingPresence
import com.dpsmpx.dpcall.archive.RecordingPresenceTracker
import com.dpsmpx.dpcall.archive.IncomingCallConsent
import com.dpsmpx.dpcall.archive.IncomingConsentState
import com.dpsmpx.dpcall.archive.RecordingStartPermit
import com.dpsmpx.dpcall.archive.RecordingLimits
import com.dpsmpx.dpcall.archive.RecordingDiagnostics
import com.dpsmpx.dpcall.archive.RecordingPump
import com.dpsmpx.dpcall.archive.AuthorizedArchive
import com.dpsmpx.dpcall.archive.ConsentPhase
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

internal fun CallManager.onRelayMessageImpl(fromCode: String, message: CallMessage) {
    AppLog.add(
        TAG,
        "relay in: ${message.t} call=${message.id.take(6)} mine=${callId.take(6)} " +
            "fromPeer=${fromCode.equals(_uiState.value.contactCode, ignoreCase = true)} " +
            "signal=${message.signal?.length ?: 0} ageMs=${System.currentTimeMillis() - message.ts}"
    )
    if (message.t == CallMessage.MISSED) {
        onMissedNotice(fromCode, message)
        return
    }
    if (abs(System.currentTimeMillis() - message.ts) > RELAY_MESSAGE_MAX_AGE_MS) return
    if (message.t == CallMessage.OFFER) {
        onRelayOffer(fromCode, message)
        return
    }
    val current = _uiState.value
    if (message.id != callId || !current.state.isActive ||
        !fromCode.equals(current.contactCode, ignoreCase = true)
    ) {
        return
    }
    peerSignalVersion = maxOf(peerSignalVersion, message.signalVersion.coerceIn(1, 2))
    when (message.t) {
        CallMessage.RINGING -> if (current.state == CallState.WAITING_FOR_ANSWER && !current.remoteRinging) {
            _uiState.update { it.copy(remoteRinging = true, peerUnreachable = false, slowToReach = false, statusMessage = app.getString(R.string.status_ringing)) }
            startRingback()
            val gen = generation
            main.postDelayed({
                if (gen == generation && state == CallState.WAITING_FOR_ANSWER) {
                    sendToPeer(CallMessage.CANCEL)
                    finish(DisconnectCause.LOCAL, app.getString(R.string.no_answer), graceful = false)
                }
            }, NO_ANSWER_TIMEOUT_MS)
        }
        CallMessage.ANSWER -> if (current.state == CallState.WAITING_FOR_ANSWER) {
            val decoded = message.signal?.let { SignalCodec.decode(it).getOrNull() }
            if (decoded != null && decoded.type == SignalType.ANSWER) applyRemoteAnswer(decoded)
        }
        CallMessage.REJECT -> if (current.state == CallState.WAITING_FOR_ANSWER) {
            finish(DisconnectCause.REMOTE, app.getString(R.string.call_declined), graceful = false,
                routeCause = com.dpsmpx.dpcall.archive.FallbackCause.REJECTED)
        }
        CallMessage.BUSY -> if (current.state == CallState.WAITING_FOR_ANSWER) {
            finish(DisconnectCause.REMOTE, app.getString(R.string.peer_busy), graceful = false,
                routeCause = com.dpsmpx.dpcall.archive.FallbackCause.BUSY)
        }
        CallMessage.CANDIDATES -> message.signal?.lineSequence()?.filter { it.isNotBlank() }
            ?.take(SignalCodec.MAX_CANDIDATES)?.forEach { addRemoteCandidate(it) }
        CallMessage.RESTART -> if (!current.isIncoming) requestIceRestart()
        CallMessage.RE_OFFER -> message.signal?.let { onRestartOffer(it) }
        CallMessage.RE_ANSWER -> message.signal?.let { onRestartAnswer(it) }
        CallMessage.CANCEL, CallMessage.BYE -> {
            if (current.state == CallState.RINGING) {
                CallNotifications.showMissedCall(app, current.contactName, current.contactCode)
                finish(DisconnectCause.MISSED, "", graceful = false, showEnded = false)
            } else {
                finish(DisconnectCause.REMOTE, app.getString(R.string.peer_ended), graceful = false)
            }
        }
    }
}

private fun CallManager.onRelayOffer(fromCode: String, message: CallMessage) {
    val signal = message.signal ?: return
    if (PeerBlockStore.get(app).blocks(fromCode)) return
    if (signalHistory.wasFinished(message.id)) {
        // Наш отказ мог потеряться — вызывающий всё ещё повторяет приглашение.
        if (signalHistory.wasRejected(message.id)) {
            RelaySignaling.send(fromCode, CallMessage(CallMessage.REJECT, message.id))
        }
        return
    }
    if (message.id == callId && state.isActive && fromCode.equals(_uiState.value.contactCode, ignoreCase = true)) {
        // Вызывающий повторяет приглашение, пока не получит подтверждение.
        if (state == CallState.RINGING) sendToPeer(CallMessage.RINGING)
        return
    }
    val known = contacts.any { it.code.equals(fromCode, ignoreCase = true) }
    val selectedCarrierPeer = com.dpsmpx.dpcall.carrier.CarrierTransport.active &&
        fromCode.equals(com.dpsmpx.dpcall.carrier.CarrierTransport.status.value.peerCode, ignoreCase = true)
    if (!known && settings.contactsOnly.value && !selectedCarrierPeer) {
        AppLog.add(TAG, "call from unknown code ignored (contacts only)")
        return
    }
    if (!known && !selectedCarrierPeer && state.isActive.not()) {
        // Не даём незнакомым кодам названивать: не больше нескольких звонков за интервал.
        val now = SystemClock.elapsedRealtime()
        if (!unknownCalls.canAccept(now)) {
            AppLog.add(TAG, "call from unknown code dropped (rate limit)")
            return
        }
        unknownCalls.record(now)
    }
    val decoded = SignalCodec.decode(signal).getOrNull() ?: return
    if (decoded.type != SignalType.OFFER) return
    if (!CallCoexistencePolicy.allowNewPeer(state.isActive,ManagedCallUiBridge.occupiesCallSession())) {
        RelaySignaling.send(fromCode, CallMessage(CallMessage.BUSY, message.id))
        return
    }
    ring(decoded, code = fromCode, id = message.id, viaRelay = true)
    peerSignalVersion = message.signalVersion.coerceIn(1, 2)
    sendToPeer(CallMessage.RINGING)
}

/**
 * «Вам звонили»: вызов не дошёл, потому что мы были не в сети. Отметка хранится на
 * релеях и приходит при каждом подключении, поэтому уже учтённые отсекаются по
 * идентификатору звонка, сохранённому на диске.
 */
private fun CallManager.onMissedNotice(fromCode: String, message: CallMessage) {
    if (!settings.missedNotices.value) return
    val now = System.currentTimeMillis()
    if (now - message.ts > MISSED_MAX_AGE_MS || message.ts - now > RELAY_MESSAGE_MAX_AGE_MS) return
    scope.launch {
        contactsLoaded.await()
        if (PeerBlockStore.get(app).blocks(fromCode)) return@launch
        val contact = contacts.firstOrNull { it.code.equals(fromCode, ignoreCase = true) }
        if (contact == null) {
            if (settings.contactsOnly.value) return@launch
            // Незнакомые коды не должны заваливать журнал: тот же предел, что и для звонков.
            val tick = SystemClock.elapsedRealtime()
            if (!unknownNotices.canAccept(tick)) return@launch
        }
        if (!settings.markCallSeen(message.id)) return@launch
        if (contact == null) unknownNotices.record(SystemClock.elapsedRealtime())
        val name = contact?.name ?: app.getString(R.string.unknown_caller)
        AppLog.add(TAG, "missed call notice: call=${message.id.take(6)} known=${contact != null}")
        runCatching {
            callLog.add(
                CallLogEntry(
                    code = fromCode, name = name, incoming = true,
                    outcome = CallOutcome.MISSED, startedAt = message.ts.coerceAtMost(now)
                )
            )
        }
        settings.addUnseenMissed()
        CallNotifications.showMissedCall(app, name, fromCode, at = message.ts.coerceAtMost(now))
    }
}

/**
 * Оставляет собеседнику отметку о звонке, который до него не дошёл. Нужна только
 * если его телефон не звонил: иначе он увидит пропущенный и так.
 */
internal fun CallManager.leaveMissedNotice() {
    val current = _uiState.value
    if (missedNoticeSent || !settings.missedNotices.value) return
    if (current.isIncoming || !current.viaRelay || current.remoteRinging || !signalFinalized) return
    if (current.state != CallState.WAITING_FOR_ANSWER) return
    missedNoticeSent = true
    sendToPeer(CallMessage.MISSED)
}

/**
 * Отправляет служебное сообщение собеседнику текущего звонка.
 * @return сколько релеев его приняли.
 */
internal fun CallManager.sendToPeer(type: String, signal: String? = null): Int {
    val code = _uiState.value.contactCode
    if (callId.isBlank() || !CodeValidator.isValid(code)) {
        AppLog.add(TAG, "relay out: $type SKIPPED (callId blank=${callId.isBlank()}, code valid=${CodeValidator.isValid(code)})")
        return 0
    }
    val accepted = RelaySignaling.send(code, CallMessage(type, callId, signal, signalVersion = 2))
    AppLog.add(TAG, "relay out: $type call=${callId.take(6)} signal=${signal?.length ?: 0} relays=$accepted")
    return accepted
}

/**
 * Повторяет сообщение: события эфемерны, а собеседник мог быть не на связи.
 * Пока не подключён ни один релей, отправка пробуется каждую секунду, но общий
 * срок повторов от этого не растёт.
 */
internal fun CallManager.startResend(type: String, signal: () -> String?, delays: List<Long>, done: () -> Boolean, onExhausted: () -> Unit = {}) {
    resendJob?.cancel()
    if (!CodeValidator.isValid(_uiState.value.contactCode)) return
    val gen = generation
    resendJob = scope.launch {
        val retry = RelayRetryBudget(delays, NO_RELAY_RETRY_MS)
        while (retry.hasTime) {
            if (gen != generation || done()) return@launch
            // Каждый повтор собирается заново — с маршрутами, найденными к этому моменту.
            val accepted = signal()?.let { sendToPeer(type, it) } ?: 0
            if (accepted == 0) RelaySignaling.reconnectNow()
            val pause = retry.nextPause(accepted != 0)
            delay(pause)
            retry.consume(pause)
        }
        if (gen == generation && !done()) onExhausted()
    }
}
