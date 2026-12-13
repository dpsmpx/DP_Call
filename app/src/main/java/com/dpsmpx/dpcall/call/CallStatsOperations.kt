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

internal fun CallManager.startStatsPolling() {
    statsJob?.cancel()
    bitrate = BitrateController()
    recentConcealment.clear()
    val gen = generation
    statsJob = scope.launch {
        while (isActive) {
            delay(2_000)
            val manager = pcm ?: break
            refreshIncomingConsent()
            incomingConsent.tick()
            refreshLocalRecordingGrant()
            if (!_uiState.value.isReconnecting) publishRecordingPresence()
            val presence = remoteRecordingTracker.current()
            _uiState.update { it.copy(remoteRecording = presence) }
            manager.pollStats { stats -> main.post { if (gen == generation) onStats(stats) } }
        }
    }
}


private fun CallManager.onStats(stats: LinkStats) {
    if (stats.route != null && stats.route != loggedRoute) {
        loggedRoute = stats.route
        AppLog.add(TAG, "media route: ${stats.route}, rtt=${stats.rttMs?.toInt()}ms loss=${stats.lossPercent.toInt()}%")
    }
    if (state != CallState.CONNECTED || _uiState.value.isReconnecting) return
    val quality = CallLinkQuality.classify(stats.lossPercent, stats.rttMs)
    if (quality != _uiState.value.quality) _uiState.update { it.copy(quality = quality) }

    // Битрейт подстраивается под потери наших пакетов у собеседника; если он
    // их не сообщает, ориентируемся на потери в обратную сторону.
    bitrate.onSample(stats.sendLossPercent ?: stats.lossPercent, stats.rttMs)?.let { bps ->
        pcm?.setMaxAudioBitrate(bps)
        AppLog.add(TAG, "audio bitrate -> ${bps / 1000} kbit/s (send loss=${stats.sendLossPercent?.toInt()}%, rtt=${stats.rttMs?.toInt()}ms)")
    }

    stats.concealedPercent?.let {
        recentConcealment.add(it)
    }
    val hearing = HearingEstimate.of(recentConcealment.averageOrNull(), stats.audioArrived)
    if (hearing != _uiState.value.hearing) _uiState.update { it.copy(hearing = hearing) }
}
