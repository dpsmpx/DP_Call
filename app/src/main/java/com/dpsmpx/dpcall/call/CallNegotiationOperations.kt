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
import com.dpsmpx.dpcall.call.CallManager.Restart

internal fun CallManager.applyRemoteAnswer(answer: DecodedSignal) {
    val gen = generation
    stopRingback()
    resendJob?.cancel()
    _uiState.update {
        it.copy(
            state = CallState.CONNECTING,
            signalToCopy = null,
            remoteRinging = false,
            peerUnreachable = false,
            slowToReach = false,
            statusMessage = app.getString(R.string.status_connecting),
            errorMessage = null
        )
    }
    pcm?.setRemoteDescription(
        sdp = SessionDescription(SessionDescription.Type.ANSWER, answer.payload.sdp),
        onSuccess = {
            main.post { if (gen == generation) onRemoteDescriptionSet(answer.payload.candidates) }
        },
        onError = { err -> main.post { if (gen == generation) fail(humanizeError(err, app.getString(R.string.error_apply_answer))) } }
    )
}

// --------------------------------------------------------- управление звонком


internal fun CallManager.onLocalSdpReady(sdp: SessionDescription) {
    pendingLocalSdp = sdp
    if (!_uiState.value.viaRelay) _uiState.update { it.copy(statusMessage = app.getString(R.string.status_gathering)) }
    val gen = generation
    val canTrickle = CodeValidator.isValid(_uiState.value.contactCode) && _uiState.value.viaRelay
    main.postDelayed({
        if (gen == generation) finalizeLocalSignal(if (canTrickle) "fast" else "timeout")
    }, if (canTrickle) ICE_FAST_GATHER_MS else ICE_GATHER_TIMEOUT_MS)
}

/** Текущий offer/answer со всеми найденными на этот момент маршрутами. */

internal fun CallManager.finalizeLocalSignal(reason: String) {
    if (signalFinalized) return
    val sdp = pendingLocalSdp ?: return
    val manager = pcm ?: return
    val signal = buildLocalSignal() ?: return
    signalFinalized = true
    sentCandidateCount = manager.getCollectedCandidates().size
    AppLog.add(TAG, "local ${sdp.type} ready ($reason), candidates: ${manager.localCandidateSummary()}")

    val isOffer = sdp.type == SessionDescription.Type.OFFER

    _uiState.update {
        // Соединение могло установиться раньше, чем сработал таймер ICE.
        if (it.state == CallState.CONNECTED) return@update it
        it.copy(
            state = if (isOffer) CallState.WAITING_FOR_ANSWER else CallState.CONNECTING,
            signalToCopy = signal,
            statusMessage = when {
                !isOffer && it.viaRelay -> app.getString(R.string.status_connecting)
                !isOffer -> app.getString(R.string.status_send_answer)
                it.viaRelay -> app.getString(R.string.status_calling)
                else -> app.getString(R.string.status_send_invite)
            }
        )
    }

    // Автоматическая доставка через релеи; ручная отправка остаётся запасным путём.
    if (isOffer) {
        startResend(
            CallMessage.OFFER, ::buildLocalSignal, OFFER_RESEND_DELAYS,
            done = { state != CallState.WAITING_FOR_ANSWER || _uiState.value.remoteRinging },
            onExhausted = {
                // Отметку оставляем сразу: звонящий может просто закрыть приложение.
                leaveMissedNotice()
                _uiState.update {
                    it.copy(peerUnreachable = true, statusMessage = app.getString(R.string.peer_offline))
                }
            }
        )
        val gen = generation
        main.postDelayed({
            val current = _uiState.value
            if (gen == generation && current.state == CallState.WAITING_FOR_ANSWER && current.viaRelay &&
                !current.remoteRinging && !current.peerUnreachable
            ) {
                _uiState.update { it.copy(slowToReach = true, statusMessage = app.getString(R.string.status_slow_to_reach)) }
            }
        }, SLOW_REACH_MS)
    } else {
        startResend(
            CallMessage.ANSWER, ::buildLocalSignal, ANSWER_RESEND_DELAYS,
            done = { state != CallState.CONNECTING }
        )
    }
}

/** Найден новый локальный маршрут: если offer/answer уже ушёл, досылаем отдельно. */
internal fun CallManager.onLocalCandidate() {
    if (!signalFinalized || candidateFlushScheduled || restart != Restart.NONE) return
    if (state == CallState.CONNECTED) return
    candidateFlushScheduled = true
    val gen = generation
    main.postDelayed({
        if (gen == generation) {
            candidateFlushScheduled = false
            flushLocalCandidates()
        }
    }, CANDIDATE_FLUSH_MS)
}

internal fun CallManager.flushLocalCandidates() {
    val manager = pcm ?: return
    if (!signalFinalized || state == CallState.CONNECTED || !state.isActive) return
    val candidates = manager.getCollectedCandidates()
    if (candidates.size == sentCandidateCount) return
    sentCandidateCount = candidates.size
    AppLog.add(TAG, "local candidates now: ${manager.localCandidateSummary()}")
    // Отправляем весь список, а не только новые: сообщения эфемерны и могут теряться.
    val list = candidates.joinToString("\n") { "${it.sdpMid}|${it.sdpMLineIndex}|${it.sdp}" }
    sendToPeer(CallMessage.CANDIDATES, list)
    // Тот же список ещё пару раз, пока соединения нет; новый список заменяет повторы.
    candidateResendJob?.cancel()
    val gen = generation
    candidateResendJob = scope.launch {
        for (pause in CANDIDATE_RESEND_DELAYS) {
            delay(pause)
            if (gen != generation || state == CallState.CONNECTED || !state.isActive || restart != Restart.NONE) return@launch
            sendToPeer(CallMessage.CANDIDATES, list)
        }
    }
    // Приглашение для ручной отправки тоже должно содержать все маршруты.
    if (_uiState.value.signalToCopy != null) {
        buildLocalSignal()?.let { fresh -> _uiState.update { it.copy(signalToCopy = fresh) } }
    }
}

internal fun CallManager.onRemoteDescriptionSet(candidates: List<String>) {
    remoteIceCandidates.onDescriptionSet(candidates,::addRemoteCandidate)
}

internal fun CallManager.addRemoteCandidate(candidateSdp: String) {
    if(!remoteIceCandidates.accept(candidateSdp))return
    try {
        val fields=RemoteIceCandidateFields.parse(candidateSdp)
        pcm?.addIceCandidate(IceCandidate(fields.mid,fields.index,fields.sdp))
        val type=RemoteIceCandidateFields.type(candidateSdp)
        AppLog.add(TAG, "remote candidate added: $type (total ${remoteIceCandidates.appliedCount})")
    } catch (e: Exception) {
        AppLog.add(TAG, "remote candidate rejected: $e")
    }
}
