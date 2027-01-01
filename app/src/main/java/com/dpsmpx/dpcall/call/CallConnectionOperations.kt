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

internal fun CallManager.onConnectionChange(newState: PeerConnection.PeerConnectionState) {
    when (newState) {
        PeerConnection.PeerConnectionState.CONNECTED -> {
            val first = _uiState.value.connectedAt == 0L
            connectionEpoch++
            stopRingback()
            resendJob?.cancel()
            _uiState.update {
                it.copy(
                    state = CallState.CONNECTED,
                    signalToCopy = null,
                    isReconnecting = false,
                    connectedAt = if (first) SystemClock.elapsedRealtime() else it.connectedAt,
                    statusMessage = app.getString(R.string.status_connected),
                    errorMessage = null
                )
            }
            refreshIncomingConsent()
            publishRecordingPresence()
            if (first) {
                telecom.setActive()
                startStatsPolling()
                startNeuralAudio()
            }
        }
        PeerConnection.PeerConnectionState.DISCONNECTED -> {
            if (state != CallState.CONNECTED) return
            markReconnecting()
            // Короткие провалы WebRTC чинит сам; если не вышло — ищем маршруты заново.
            val gen = generation
            val epoch = connectionEpoch
            main.postDelayed({
                if (gen == generation && epoch == connectionEpoch) requestIceRestart()
            }, 2_500)
        }
        PeerConnection.PeerConnectionState.FAILED -> {
            if (_uiState.value.connectedAt != 0L) {
                markReconnecting()
                requestIceRestart()
            } else if (!setupGraceScheduled) {
                // Собеседник мог ещё не получить наш ответ или не дослать маршруты:
                // первый отказ ICE — не приговор, соединение может подняться позже.
                setupGraceScheduled = true
                val gen = generation
                val grace = if (_uiState.value.viaRelay) SETUP_GRACE_RELAY_MS else SETUP_GRACE_MANUAL_MS
                AppLog.add(TAG, "ICE failed before connect, waiting ${grace / 1000}s for late candidates")
                main.postDelayed({
                    if (gen == generation && state.isActive && _uiState.value.connectedAt == 0L) {
                        // Путь найден, а соединения нет — сорвалось рукопожатие DTLS (в России
                        // его режут по «отпечатку»); иначе не нашёлся сам путь (STUN/TURN).
                        val dtls = pcm?.iceConnected == true
                        AppLog.add(TAG, if (dtls) "failed: DTLS after ICE connected" else "failed: no ICE path")
                        fail(app.getString(if (dtls) R.string.error_dtls_blocked else R.string.error_no_path), technicalRouteFailure = true)
                    }
                }, grace)
            }
        }
        PeerConnection.PeerConnectionState.CLOSED -> interruptIncomingConsent()
        PeerConnection.PeerConnectionState.CONNECTING -> {
            if (state == CallState.CONNECTING && _uiState.value.signalToCopy == null) {
                _uiState.update { it.copy(statusMessage = app.getString(R.string.status_connecting)) }
            }
        }
        else -> {}
    }
}

private fun CallManager.markReconnecting() {
    interruptIncomingConsent()
    if (_uiState.value.isReconnecting) return
    remoteRecordingTracker.reset()
    _uiState.update {
        it.copy(remoteRecording = RecordingPresence.UNKNOWN, isReconnecting = true, quality = LinkQuality.POOR, statusMessage = app.getString(R.string.status_reconnecting))
    }
    val gen = generation
    val epoch = connectionEpoch
    main.postDelayed({
        if (gen == generation && epoch == connectionEpoch && _uiState.value.isReconnecting) {
            sendToPeer(CallMessage.BYE)
            finish(DisconnectCause.REMOTE, app.getString(R.string.connection_lost), graceful = false)
        }
    }, RECONNECT_TIMEOUT_MS)
}

// ------------------------------------------------- пересогласование соединения


/**
 * Запускает поиск маршрутов заново. Новый Offer всегда создаёт вызывавшая
 * сторона (чтобы обе не начали одновременно); вызванная просит её об этом.
 */
internal fun CallManager.requestIceRestart() {
    if (state != CallState.CONNECTED || restart != Restart.NONE) return
    AppLog.add(TAG, "ice restart requested (incoming=${_uiState.value.isIncoming})")
    val now = SystemClock.elapsedRealtime()
    if (now - lastRestartAt < RESTART_MIN_INTERVAL_MS) return
    lastRestartAt = now
    interruptIncomingConsent()
    val gen = generation
    // Если связь так и не вернулась — пробуем ещё раз.
    main.postDelayed({
        if (gen == generation && _uiState.value.isReconnecting) requestIceRestart()
    }, 10_000)

    if (_uiState.value.isIncoming) {
        sendToPeer(CallMessage.RESTART)
        return
    }
    val manager = pcm ?: return
    restart = Restart.OFFERING
    restartSent = false
    manager.createRestartOffer(
        onSuccess = { main.post { if (gen == generation) awaitRestartCandidates(gen) } },
        onError = { main.post { if (gen == generation) restart = Restart.NONE } }
    )
}

private fun CallManager.awaitRestartCandidates(gen: Int) {
    main.postDelayed({ if (gen == generation) onRestartGathered() }, RESTART_GATHER_TIMEOUT_MS)
}

/** Кандидаты собраны: локальное описание готово к отправке собеседнику. */
internal fun CallManager.onRestartGathered() {
    if (restart == Restart.NONE || restartSent) return
    val sdp = pcm?.localSdp() ?: return
    restartSent = true
    val gen = generation
    restartJob?.cancel()
    if (restart == Restart.OFFERING) {
        val signal = SignalCodec.encode(SignalType.OFFER, SdpPayload(sdp = sdp, identity = myIdentity, callId = callId))
        restartJob = scope.launch {
            repeat(8) {
                if (gen != generation || restart != Restart.OFFERING) return@launch
                sendToPeer(CallMessage.RE_OFFER, signal)
                delay(2_500)
            }
            if (gen == generation && restart == Restart.OFFERING) restart = Restart.NONE
        }
    } else {
        val signal = SignalCodec.encode(SignalType.ANSWER, SdpPayload(sdp = sdp, identity = myIdentity, callId = callId))
        lastReAnswer = signal
        restart = Restart.NONE
        restartJob = scope.launch {
            repeat(3) {
                if (gen != generation) return@launch
                sendToPeer(CallMessage.RE_ANSWER, signal)
                delay(2_000)
            }
        }
    }
}

internal fun CallManager.onRestartOffer(signal: String) {
    if (state != CallState.CONNECTED || !_uiState.value.isIncoming) return
    val key = signal.hashCode()
    if (key == lastReOfferKey) {
        // Повтор уже обработанного предложения — наш ответ, видимо, потерялся.
        lastReAnswer?.let { sendToPeer(CallMessage.RE_ANSWER, it) }
        return
    }
    if (restart != Restart.NONE) return
    val decoded = SignalCodec.decode(signal).getOrNull() ?: return
    if (decoded.type != SignalType.OFFER) return
    val manager = pcm ?: return
    interruptIncomingConsent()
    lastReOfferKey = key
    lastReAnswer = null
    restart = Restart.ANSWERING
    restartSent = false
    val gen = generation
    val onError: (String) -> Unit = { main.post { if (gen == generation) restart = Restart.NONE } }
    manager.setRemoteDescription(
        sdp = SessionDescription(SessionDescription.Type.OFFER, decoded.payload.sdp),
        onSuccess = {
            main.post {
                if (gen != generation) return@post
                manager.createAnswer(
                    onSuccess = { main.post { if (gen == generation) awaitRestartCandidates(gen) } },
                    onError = onError
                )
            }
        },
        onError = onError
    )
}

internal fun CallManager.onRestartAnswer(signal: String) {
    if (restart != Restart.OFFERING || !restartSent) return
    val decoded = SignalCodec.decode(signal).getOrNull() ?: return
    if (decoded.type != SignalType.ANSWER) return
    restart = Restart.NONE
    restartJob?.cancel()
    pcm?.setRemoteDescription(
        sdp = SessionDescription(SessionDescription.Type.ANSWER, decoded.payload.sdp),
        onSuccess = {},
        onError = { Log.w(TAG, "Restart answer rejected: $it") }
    )
}
