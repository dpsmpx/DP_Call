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

internal fun CallManager.ring(offer: DecodedSignal, code: String, id: String, viaRelay: Boolean) {
    val gen = beginCall()
    callId = id
    // Телефон звонит — отметка о пропущенном для этого же звонка уже не нужна.
    settings.markCallSeen(id)
    callStartedAt = System.currentTimeMillis()
    val contact = contacts.firstOrNull { it.code.equals(code, ignoreCase = true) }
    val name = contact?.name ?: app.getString(R.string.unknown_caller)
    pendingOffer = offer
    _uiState.update {
        freshState().copy(
            state = CallState.RINGING,
            isIncoming = true,
            contactName = name,
            contactCode = code,
            isKnownContact = contact != null,
            viaRelay = viaRelay,
            statusMessage = app.getString(R.string.incoming_call)
        )
    }
    ensureService()
    startTelecom(name, code, incoming = true)
    main.postDelayed({
        if (gen == generation && state == CallState.RINGING) {
            CallNotifications.showMissedCall(app, name, code)
            finish(DisconnectCause.MISSED, app.getString(R.string.missed_call), graceful = false)
        }
    }, RING_TIMEOUT_MS)
}

// ------------------------------------------------------- сигналы через релеи

internal fun CallManager.acceptIncomingImpl(): Boolean {
    if (state != CallState.RINGING) return false
    if(ManagedCallUiBridge.occupiesCallSession())return false
    val offer = pendingOffer ?: return false
    if (!hasMicPermission()) return false
    val gen = generation
    pendingOffer = null

    _uiState.update { it.copy(state = CallState.CREATING_ANSWER, statusMessage = app.getString(R.string.status_connecting)) }
    // Приложение сейчас на экране — сервис с доступом к микрофону точно запустится.
    ensureService()
    telecom.answer()
    startAudio()

    val manager = createPeer(gen) ?: return true
    manager.setRemoteDescription(
        sdp = SessionDescription(SessionDescription.Type.OFFER, offer.payload.sdp),
        onSuccess = {
            main.post {
                if (gen != generation) return@post
                onRemoteDescriptionSet(offer.payload.candidates)
                manager.createAnswer(
                    onSuccess = { sdp -> main.post { if (gen == generation) onLocalSdpReady(sdp) } },
                    onError = { err -> main.post { if (gen == generation) fail(humanizeError(err, app.getString(R.string.error_create_answer))) } }
                )
            }
        },
        onError = { err -> main.post { if (gen == generation) fail(humanizeError(err, app.getString(R.string.error_apply_invite))) } }
    )
    return true
}
