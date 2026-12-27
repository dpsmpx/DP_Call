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

internal fun CallManager.humanizeError(raw: String, fallback: String): String {
    val lower = raw.lowercase()
    return when {
        "permission" in lower || "record" in lower ->
            app.getString(R.string.error_mic_permission)
        "network" in lower || "ice" in lower ->
            app.getString(R.string.error_network)
        raw.isBlank() -> fallback
        else -> "$fallback ($raw)"
    }
}


internal fun CallManager.finish(
    telecomCause: Int,
    message: String,
    graceful: Boolean,
    showEnded: Boolean = true,
    outcome: CallOutcome? = null,
    routeCause: com.dpsmpx.dpcall.archive.FallbackCause? = null
) {
    val prev = _uiState.value
    AppLog.add(TAG, "finish: \"$message\" in state=${prev.state} telecomCause=$telecomCause")
    recordCall(prev, outcome)
    releaseResources(telecomCause, graceful)
    val fallback = com.dpsmpx.dpcall.archive.FallbackCausePolicy.peerTerminal(!prev.isIncoming,prev.state.isActive,
        prev.connectedAt,prev.routePeerCreatedAt,routeCause,com.dpsmpx.dpcall.telephony.ContactRoutePreferences(app).forwardReasons())
    if (showEnded && fallback!=null && routeCause!=null) {
        showFailure(prev.contactName,prev.contactCode,message,fallback,routeCause)
        return
    }
    if (!showEnded) {
        _uiState.update { freshState() }
        return
    }
    val duration = if (prev.connectedAt != 0L) (SystemClock.elapsedRealtime() - prev.connectedAt) / 1000 else 0L
    _uiState.update {
        freshState().copy(
            state = CallState.ENDED,
            isIncoming = prev.isIncoming,
            contactName = prev.contactName,
            contactCode = prev.contactCode,
            durationSec = duration,
            localRecording = _uiState.value.localRecording,
            recordingDiagnostics = _uiState.value.recordingDiagnostics,
            statusMessage = message
        )
    }
    val gen = generation
    pendingSoundReview.value = SoundReview.afterCall(prev, gen, ManagedCallUiBridge.occupiesCallSession(),
        settings.sound::reviewed)
    main.postDelayed({
        if (gen == generation && state == CallState.ENDED) _uiState.update { freshState() }
    }, ENDED_SCREEN_MS)
}

/** Записывает завершившийся звонок в журнал. */
private fun CallManager.recordCall(prev: CallUiState, outcome: CallOutcome?) {
    if (!prev.state.isActive || prev.contactCode.isBlank()) return
    val connected = prev.connectedAt != 0L
    val entry = CallLogEntry(
        code = prev.contactCode,
        name = prev.contactName,
        incoming = prev.isIncoming,
        outcome = when {
            connected -> CallOutcome.ANSWERED
            outcome != null -> outcome
            prev.isIncoming -> CallOutcome.MISSED
            else -> CallOutcome.NOT_CONNECTED
        },
        startedAt = if (callStartedAt != 0L) callStartedAt else System.currentTimeMillis(),
        durationSec = if (connected) (SystemClock.elapsedRealtime() - prev.connectedAt) / 1000 else 0L,
        journalIds=if(connected)callJournalIds.toList()else emptyList()
    )
    if (entry.outcome == CallOutcome.MISSED) settings.addUnseenMissed()
    scope.launch { runCatching { callLog.add(entry) } }
}

internal fun CallManager.fail(message: String, technicalRouteFailure: Boolean = false) {
    AppLog.add(TAG, "FAIL: $message")
    val prev = _uiState.value
    if (prev.state.isActive) sendToPeer(CallMessage.BYE)
    recordCall(prev, null)
    val auto = com.dpsmpx.dpcall.telephony.AutomaticForwardBridge.terminal(prev,technicalRouteFailure)
    releaseResources(DisconnectCause.LOCAL, graceful = false)
    val fallback = com.dpsmpx.dpcall.archive.RouteFallbackPolicy.failedPeer(
        !prev.isIncoming, prev.state.isActive, prev.connectedAt, technicalRouteFailure, prev.routePeerCreatedAt)
    showFailure(prev.contactName, prev.contactCode, message, fallback)
    if(fallback!=null)com.dpsmpx.dpcall.telephony.AutomaticForwardBridge.publish(auto)
}

internal fun CallManager.showFailure(name: String, code: String, message: String, fallbackCreatedAt: Long? = null,
    fallbackCause: com.dpsmpx.dpcall.archive.FallbackCause = com.dpsmpx.dpcall.archive.FallbackCause.TECHNICAL) {
    _uiState.update {
        freshState().copy(
            state = CallState.FAILED,
            contactName = name,
            contactCode = code,
            errorMessage = message,
            fallbackPeerCreatedAt = fallbackCreatedAt,
            fallbackCause = if(fallbackCreatedAt!=null)fallbackCause else null,
            statusMessage = app.getString(R.string.status_failed)
        )
    }
}
