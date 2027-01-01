package com.dpsmpx.dpcall.call

import com.dpsmpx.dpcall.webrtc.CallState
import com.dpsmpx.dpcall.webrtc.AudioRoute
import com.dpsmpx.dpcall.webrtc.HearQuality
import com.dpsmpx.dpcall.archive.RecordingPresence
import com.dpsmpx.dpcall.archive.IncomingConsentState
import com.dpsmpx.dpcall.archive.RecordingDiagnostics

enum class LinkQuality { UNKNOWN, GOOD, FAIR, POOR }

enum class LocalRecordingPhase { IDLE, WAITING, AUTH_REQUIRED, PREPARING, ACTIVE, STOPPING, SAVED, PARTIAL, FAILED, CANCELLED }

data class CallUiState(
    val state: CallState = CallState.IDLE,
    val isIncoming: Boolean = false,
    val contactName: String = "",
    val contactCode: String = "",
    /** Собеседник есть в контактах (иначе на экране предлагается его добавить). */
    val isKnownContact: Boolean = true,
    /** Строка DPCALL1, которую нужно передать собеседнику. */
    val signalToCopy: String? = null,
    val isMuted: Boolean = false,
    val isRemoteMuted: Boolean = false,
    val isOnHold: Boolean = false,
    val isReconnecting: Boolean = false,
    /** Собеседник достижим через релеи — ручной обмен кодами не нужен. */
    val viaRelay: Boolean = false,
    /** Телефон собеседника уже звонит. */
    val remoteRinging: Boolean = false,
    /** Вызов не дошёл: собеседник не в сети. Остаётся ручная отправка приглашения. */
    val peerUnreachable: Boolean = false,
    /** Подтверждения «звонит» всё нет: вызов продолжается, но ручная отправка уже предложена. */
    val slowToReach: Boolean = false,
    val audioRoute: AudioRoute = AudioRoute.EARPIECE,
    val availableRoutes: List<AudioRoute> = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER),
    val sound: com.dpsmpx.dpcall.webrtc.CallSound = com.dpsmpx.dpcall.webrtc.CallSound.LIGHT,
    val neuralStatus: com.dpsmpx.dpcall.webrtc.NeuralStatus = com.dpsmpx.dpcall.webrtc.NeuralStatus.OFF,
    val quality: LinkQuality = LinkQuality.UNKNOWN,
    /** Насколько хорошо слышно собеседника: доля потерянного и восполненного звука. */
    val hearing: HearQuality = HearQuality.UNKNOWN,
    /** SystemClock.elapsedRealtime() момента соединения, 0 — ещё не соединились. */
    val connectedAt: Long = 0L,
    /** Длительность разговора (для экрана завершения), сек. */
    val durationSec: Long = 0L,
    val errorMessage: String? = null,
    val statusMessage: String = "",
    val remoteRecording: RecordingPresence = RecordingPresence.UNKNOWN,
    val incomingConsent: IncomingConsentState = IncomingConsentState(),
    val localRecording: LocalRecordingPhase = LocalRecordingPhase.IDLE,
    val recordingAvailable: Boolean = false,
    val recordingDiagnostics: RecordingDiagnostics? = null,
    /** Local identity snapshot; never serialized in signaling. Only terminal technical failure enables a suggestion. */
    val routePeerCreatedAt: Long? = null,
    val fallbackPeerCreatedAt: Long? = null,
    val fallbackCause: com.dpsmpx.dpcall.archive.FallbackCause? = null
)
