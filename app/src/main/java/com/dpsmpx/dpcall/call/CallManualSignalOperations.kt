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

internal fun CallManager.handleSignalImpl(raw: String, auto: Boolean = false, autoAccept: Boolean = false): SignalResult {
    if (IdentityRepository.recoveryRequired.value) {
        return if (auto) SignalResult.Ignored else SignalResult.Invalid(app.getString(R.string.backup_identity_unavailable))
    }
    val text = SignalCodec.extract(raw) ?: raw
    val decoded = SignalCodec.decode(text).getOrElse {
        return SignalResult.Invalid(app.getString(R.string.error_bad_signal))
    }
    val key = manualSignalKey(text)
    val remoteId = decoded.payload.identity
    if (com.dpsmpx.dpcall.carrier.CarrierTransport.active &&
        (!com.dpsmpx.dpcall.carrier.CarrierTransport.ready ||
            !remoteId.equals(com.dpsmpx.dpcall.carrier.CarrierTransport.status.value.peerCode, ignoreCase = true))) {
        return if (auto) SignalResult.Ignored else SignalResult.Invalid(app.getString(R.string.carrier_join_first))
    }
    if (remoteId != null && remoteId.equals(myIdentity, ignoreCase = true)) return SignalResult.Own
    // Ручная передача идёт через чужие приложения и буфер обмена: единственное, что
    // доказывает автора сигнала, — подпись его ключом. Без неё имя звонящего можно
    // было бы подделать, а чужой «ответ» — подставить в исходящий звонок.
    if (!decoded.verified || remoteId == null) {
        AppLog.add(TAG, "manual signal rejected: signature missing or invalid")
        return if (auto) SignalResult.Ignored else SignalResult.Invalid(app.getString(R.string.error_unsigned_signal))
    }

    return when (decoded.type) {
        SignalType.OFFER -> {
            if (PeerBlockStore.get(app).blocks(remoteId))
                return if (auto) SignalResult.Ignored else SignalResult.Invalid(app.getString(R.string.peer_blocked_invite))
            val age = abs(System.currentTimeMillis() - decoded.payload.ts)
            if (auto && (signalHistory.wasHandled(key) || age > AUTO_OFFER_MAX_AGE_MS)) return SignalResult.Ignored
            // Старое приглашение бесполезно (звонящий уже не ждёт) и может быть повтором.
            if (age > AUTO_OFFER_MAX_AGE_MS) {
                return SignalResult.Invalid(app.getString(R.string.error_signal_expired))
            }
            if (state.isActive) {
                // То же приглашение могло уже прийти через релеи.
                val sameCall = decoded.payload.callId != null && decoded.payload.callId == callId
                return if (sameCall || signalHistory.wasHandled(key)) SignalResult.Ignored else SignalResult.Busy
            }
            if(ManagedCallUiBridge.occupiesCallSession())
                return if(auto)SignalResult.Ignored else SignalResult.Busy
            signalHistory.markHandled(key)
            val id = decoded.payload.callId ?: UUID.randomUUID().toString()
            if (signalHistory.wasFinished(id)) return SignalResult.Ignored
            ring(decoded, code = remoteId, id = id, viaRelay = false)
            if (autoAccept) acceptIncoming()
            SignalResult.Ringing
        }
        SignalType.ANSWER -> {
            if (state != CallState.WAITING_FOR_ANSWER) {
                return if (auto) SignalResult.Ignored else SignalResult.Unexpected
            }
            if (auto && signalHistory.wasHandled(key)) return SignalResult.Ignored
            // Ответ принимается только от того, кому мы звоним.
            if (!remoteId.equals(_uiState.value.contactCode, ignoreCase = true)) {
                AppLog.add(TAG, "manual answer rejected: signed by someone else")
                return if (auto) SignalResult.Ignored else SignalResult.Invalid(app.getString(R.string.error_answer_wrong_sender))
            }
            if (decoded.payload.callId != callId) return SignalResult.Invalid(app.getString(R.string.answer_not_expected))
            signalHistory.markHandled(key)
            applyRemoteAnswer(decoded)
            SignalResult.AnswerApplied
        }
    }
}
