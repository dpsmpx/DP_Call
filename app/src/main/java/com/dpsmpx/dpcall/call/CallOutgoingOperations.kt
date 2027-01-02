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

internal fun CallManager.startOutgoingImpl(contactName: String, contactCode: String) {
    if (state.isActive) return
    if (IdentityRepository.recoveryRequired.value) {
        showFailure(contactName, contactCode, app.getString(R.string.backup_identity_unavailable))
        return
    }
    if(ManagedCallUiBridge.occupiesCallSession()){
        showFailure(contactName,contactCode,app.getString(R.string.managed_call_peer_busy))
        return
    }
    if (com.dpsmpx.dpcall.carrier.CarrierTransport.active &&
        (!com.dpsmpx.dpcall.carrier.CarrierTransport.ready ||
            !contactCode.equals(com.dpsmpx.dpcall.carrier.CarrierTransport.status.value.peerCode, ignoreCase = true))) {
        showFailure(contactName, contactCode, app.getString(R.string.carrier_join_first))
        return
    }
    if (!hasMicPermission()) {
        showFailure(contactName, contactCode, app.getString(R.string.error_mic_permission))
        return
    }
    val gen = beginCall()
    callId = UUID.randomUUID().toString()
    callStartedAt = System.currentTimeMillis()
    val reachable = CodeValidator.isValid(contactCode)
    _uiState.update {
        freshState().copy(
            state = CallState.CREATING_OFFER,
            isIncoming = false,
            contactName = contactName,
            contactCode = contactCode,
            routePeerCreatedAt = contacts.singleOrNull { it.code == contactCode }?.createdAt,
            viaRelay = reachable,
            statusMessage = if (reachable) app.getString(R.string.status_calling) else app.getString(R.string.status_preparing_invite)
        )
    }
    ensureService()
    startTelecom(contactName, contactCode, incoming = false)
    startAudio()

    val manager = createPeer(gen) ?: return
    manager.createOffer(
        onSuccess = { sdp -> main.post { if (gen == generation) onLocalSdpReady(sdp) } },
        onError = { err -> main.post { if (gen == generation) fail(humanizeError(err, app.getString(R.string.error_create_invite))) } }
    )
}

// ----------------------------------------------------------------- входящий
