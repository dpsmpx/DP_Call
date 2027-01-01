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

internal fun CallManager.startRingback() {
    stopRingback()
    try {
        ringback = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 50).also {
            it.startTone(ToneGenerator.TONE_SUP_RINGTONE)
        }
    } catch (e: Exception) {
        Log.w(TAG, "Ringback tone unavailable", e)
    }
}

internal fun CallManager.stopRingback() {
    try {
        ringback?.let {
            it.stopTone()
            it.release()
        }
    } catch (e: Exception) {
        Log.w(TAG, "Ringback release failed", e)
    }
    ringback = null
}

internal fun CallManager.ensureService() {
    if (CallService.start(app)) {
        serviceFallback = false
    } else {
        serviceFallback = true
        CallNotifications.notifyDirect(app, _uiState.value)
    }
}


internal fun CallManager.applyMicState() {
    val s = _uiState.value
    pcm?.setMicrophoneEnabled(!s.isMuted && !s.isOnHold)
}


internal fun CallManager.startTelecom(name: String, code: String, incoming: Boolean) {
    if (!telecom.start(name, code, incoming)) {
        useFallbackRouting = true
    }
}

internal fun CallManager.startAudio() {
    audio.start()
    ensureFallbackRouting()
}

internal fun CallManager.ensureFallbackRouting() {
    if (!useFallbackRouting || telecom.isReady) return
    audio.startRouting { current, available ->
        if(current != _uiState.value.audioRoute) {
            pcm?.resetSoundHistory()
            stopLocalRecording()
        }
        _uiState.update { it.copy(audioRoute = current, availableRoutes = available) }
    }
}
