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
import com.dpsmpx.dpcall.webrtc.CallSound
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

/**
 * Единственный на процесс «движок» звонка.
 *
 * Живёт дольше Activity: звонок продолжается в свёрнутом приложении, а управлять
 * им можно из UI, из уведомления ([CallService]) и с гарнитуры ([TelecomBridge]).
 * Все публичные методы вызываются с главного потока.
 */
@SuppressLint("StaticFieldLeak") // хранится только applicationContext
object CallManager {
    internal const val TAG = "CallManager"
    /** Ручной обмен: ждём все маршруты, досылать их потом нечем. */
    internal const val ICE_GATHER_TIMEOUT_MS = 8_000L
    /** Через релеи: отправляем сразу, остальные маршруты досылаем по мере нахождения. */
    internal const val ICE_FAST_GATHER_MS = 1_000L
    internal const val CANDIDATE_FLUSH_MS = 300L
    /** Сколько ждать соединения после первого отказа ICE, прежде чем сдаться. */
    internal const val SETUP_GRACE_RELAY_MS = 20_000L
    internal const val SETUP_GRACE_MANUAL_MS = 180_000L
    internal const val RING_TIMEOUT_MS = 60_000L
    internal const val RECONNECT_TIMEOUT_MS = 30_000L
    private const val UNKNOWN_CALL_LIMIT = 3
    private const val UNKNOWN_CALL_WINDOW_MS = 10 * 60_000L
    internal const val RESTART_MIN_INTERVAL_MS = 4_000L
    internal const val RESTART_GATHER_TIMEOUT_MS = 4_000L
    internal const val ENDED_SCREEN_MS = 1_800L
    internal const val AUTO_OFFER_MAX_AGE_MS = 30 * 60_000L
    /**
     * Паузы между повторами приглашения: чаще в первые секунды, когда собеседник,
     * скорее всего, на связи и потерялось одно сообщение; всего около 45 секунд.
     */
    internal val OFFER_RESEND_DELAYS = listOf(1_500L, 2_500L, 4_000L) + List(7) { 5_000L }
    internal val ANSWER_RESEND_DELAYS = listOf(1_000L, 1_500L, 2_500L, 3_000L, 3_000L, 3_000L)
    /** Повторы списка маршрутов: каждое сообщение может потеряться по пути. */
    internal val CANDIDATE_RESEND_DELAYS = listOf(1_500L, 3_000L)
    /** Нет ни одного релея: проверяем связь чаще, но не дольше общего срока повторов. */
    internal const val NO_RELAY_RETRY_MS = 1_000L
    internal const val NO_ANSWER_TIMEOUT_MS = 65_000L
    /** С запасом на неточные часы устройств; повторы отсекаются по идентификатору звонка. */
    internal const val RELAY_MESSAGE_MAX_AGE_MS = 5 * 60_000L
    /** Через сколько без подтверждения «звонит» честно говорим, что собеседник пока не отвечает. */
    internal const val SLOW_REACH_MS = 12_000L
    /** Отметка о пропущенном старше срока хранения на релеях — повтор или сбитые часы. */
    internal const val MISSED_MAX_AGE_MS = 49 * 3600_000L
    /** Сколько замеров (по 2 с) усредняет индикатор слышимости. */
    private const val HEARING_WINDOW = 3
    private const val MSG_BYE = "bye"
    private const val MSG_MUTE = "mute:"

    internal lateinit var app: Context
    internal val main = Handler(Looper.getMainLooper())
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    internal lateinit var audio: AudioCallManager
    internal lateinit var telecom: TelecomBridge
    internal var pcm: PeerConnectionManager? = null
    internal val remoteRecordingTracker = RecordingPresenceTracker(SystemClock::elapsedRealtime)
    internal val incomingConsent = IncomingCallConsent(SystemClock::elapsedRealtime) { pcm?.sendControl(it) == true }
    // Only the worker may promote presence after real PCM has been written.
    private var localRecordingPresence = RecordingPresence.INACTIVE
    private var recordingPermit: RecordingStartPermit? = null
    private var recordingWorker: CallRecordingWorker? = null
    private var preparingRecording = false

    internal var myIdentity: String? = null
    /** Секретный ключ — для подписи приглашений и ответов. */
    private var mySecret: ByteArray? = null

    /**
     * Одноразовый для процесса токен: только уведомление самого приложения может
     * попросить MainActivity принять звонок. Без него стороннее приложение могло бы
     * запустить Activity с нужным действием и «снять трубку» за пользователя.
     */
    val answerToken: String = UUID.randomUUID().toString()

    /** Время последних вызовов с незнакомых кодов — для ограничения частоты. */
    internal val unknownCalls = UnknownCallerWindow(UNKNOWN_CALL_LIMIT,UNKNOWN_CALL_WINDOW_MS)
    internal val unknownNotices = UnknownCallerWindow(UNKNOWN_CALL_LIMIT,UNKNOWN_CALL_WINDOW_MS)
    internal var contacts: List<Contact> = emptyList()
    /** Контакты прочитаны с диска: до этого нельзя судить, знаком ли нам звонивший. */
    internal val contactsLoaded = CompletableDeferred<Unit>()
    /** Отметка о пропущенном для текущего исходящего звонка уже оставлена. */
    internal var missedNoticeSent = false

    /** Увеличивается при каждом новом звонке и при завершении — отсекает устаревшие колбэки. */
    internal var generation = 0
    internal var pendingOffer: DecodedSignal? = null
    internal var pendingLocalSdp: SessionDescription? = null
    internal var signalFinalized = false
    internal var peerSignalVersion = 1
    internal var useFallbackRouting = false
    internal var statsJob: Job? = null
    internal var resendJob: Job? = null
    internal var candidateResendJob: Job? = null

    // Пересогласование соединения (ICE restart) при смене сети или обрыве.
    internal enum class Restart { NONE, OFFERING, ANSWERING }
    internal var restart = Restart.NONE
    internal var restartSent = false
    internal var restartJob: Job? = null
    internal var lastRestartAt = 0L
    internal var lastReOfferKey = 0
    internal var lastReAnswer: String? = null
    /** Растёт при каждом восстановлении связи — чтобы старый таймер обрыва не завершил звонок. */
    internal var connectionEpoch = 0

    // Маршруты собеседника: до установки его описания копятся, потом применяются.
    internal val remoteIceCandidates = RemoteIceCandidates()
    internal var candidateFlushScheduled = false
    internal var sentCandidateCount = 0
    internal var setupGraceScheduled = false

    internal lateinit var callLog: CallLogRepository
    internal var callStartedAt = 0L
    internal val callJournalIds=LinkedHashSet<String>()
    internal var ringback: ToneGenerator? = null
    internal lateinit var settings: AppSettings

    /** Идентификатор текущего звонка в сигнальном канале. */
    internal var callId = ""
    internal val signalHistory = CallSignalHistory()
    /** Система не дала запустить CallService из фона — уведомление показываем сами. */
    internal var serviceFallback = false

    internal val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    internal val state: CallState get() = _uiState.value.state

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        audio = AudioCallManager(app)
        telecom = TelecomBridge(app, scope, telecomListener)
        settings = AppSettings.get(app)
        callLog = CallLogRepository(app)
        scope.launch {
            var wasOccupied=false
            ManagedCallUiBridge.state.collect { managed ->
                val occupied=managed.owner!=null
                if (occupied) pendingSoundReview.value = null
                if(occupied&&!wasOccupied&&state.isActive){
                    // Stop recording and revoke consent, never disconnect the existing call.
                    if(state==CallState.RINGING)declineIncoming()
                    else interruptIncomingConsent()
                }
                wasOccupied=occupied
            }
        }
        _uiState.update { it.copy(sound = settings.sound.current) }
        scope.launch {
            // Журнал переходов состояния — для отчёта об ошибке.
            var last = ""
            uiState.collect { s ->
                val line = "state=${s.state} incoming=${s.isIncoming} relay=${s.viaRelay} ringing=${s.remoteRinging} " +
                    "reconnecting=${s.isReconnecting} muted=${s.isMuted} route=${s.audioRoute} status=\"${s.statusMessage}\"" +
                    (s.errorMessage?.let { " error=\"$it\"" } ?: "")
                if (line != last) {
                    last = line
                    AppLog.add(TAG, line)
                }
            }
        }
        scope.launch {
            // Запасной путь уведомлений, когда foreground-сервис звонка недоступен.
            uiState.collect { state ->
                // Keep the incoming UI available even if Android denies the foreground service.
                updateIncomingWindow(state)
                if (!serviceFallback) return@collect
                if (state.state.isActive) {
                    CallNotifications.notifyDirect(app, state)
                } else {
                    serviceFallback = false
                    CallNotifications.cancelDirect(app)
                }
            }
        }

        val identityRepo = IdentityRepository(app)
        scope.launch {
            reloadIdentity()
            identityRepo.identityFlow.collect { id -> id?.let { myIdentity = it.value } }
        }
        scope.launch {
            ContactsRepository(app).contactsFlow.collect { list ->
                contacts = list
                contactsLoaded.complete(Unit)
                // При холодном старте через «Поделиться» звонок может начаться раньше,
                // чем загрузятся контакты, — подставляем имя, как только оно известно.
                val current = _uiState.value
                if (current.state != CallState.IDLE && current.contactCode.isNotBlank()) {
                    list.firstOrNull { it.code.equals(current.contactCode, ignoreCase = true) }?.let { contact ->
                        if (contact.name != current.contactName || !current.isKnownContact) {
                            _uiState.update { it.copy(contactName = contact.name, isKnownContact = true) }
                        }
                    }
                }
            }
        }
    }

    private suspend fun reloadIdentity() {
        runCatching {
            val keys = IdentityRepository(app).loadKeys()
            mySecret = keys.secret
            myIdentity = keys.code
        }
    }

    /** Ключи заменены (восстановление из резервной копии): подписываем уже новыми. */
    fun onIdentityChanged() {
        scope.launch { reloadIdentity() }
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    // ---------------------------------------------------------------- исходящий

    fun startOutgoing(contactName: String, contactCode: String) = startOutgoingImpl(contactName, contactCode)

    /**
     * Обрабатывает строку DPCALL1 (из «Поделиться», буфера обмена или ручной вставки).
     *
     * @param auto сигнал найден автоматически (буфер обмена): устаревшие и уже
     *   обработанные строки тихо пропускаются.
     * @param autoAccept сразу принять Offer без «звонка» — пользователь сам его вставил.
     */
    fun handleSignal(raw: String, auto: Boolean = false, autoAccept: Boolean = false): SignalResult = handleSignalImpl(raw, auto, autoAccept)

    private fun updateIncomingWindow(state: CallUiState) {
        if (state.state == CallState.RINGING) {
            val ring = generation
            internetWindow.show(app, ring, state.contactName.ifBlank { app.getString(R.string.unknown_caller) },
                current = { generation == ring && uiState.value.state == CallState.RINGING },
                answer = { CallNotifications.openApp(app, answer = true) },
                decline = { declineIncoming() })
        } else internetWindow.reset()
    }

    /** Сообщение сигнального канала. Отправитель уже проверен криптографически. */
    fun onRelayMessage(fromCode: String, message: CallMessage) = onRelayMessageImpl(fromCode, message)
    /** @return false, если принять нельзя (нет звонка или нет доступа к микрофону). */
    fun acceptIncoming(): Boolean = acceptIncomingImpl()

    fun declineIncoming() {
        if (state != CallState.RINGING) return
        signalHistory.reject(callId)
        sendToPeer(CallMessage.REJECT)
        finish(DisconnectCause.REJECTED, app.getString(R.string.call_declined), graceful = false, showEnded = false, outcome = CallOutcome.DECLINED)
    }

    fun toggleMute() = setMuted(!_uiState.value.isMuted)

    fun setMuted(muted: Boolean) {
        if (!state.isActive || state == CallState.RINGING) return
        if (!muted) {
            // Гарнитура могла выключить микрофон на уровне системы — включаем обратно.
            runCatching {
                val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                if (am.isMicrophoneMute) am.isMicrophoneMute = false
            }
        }
        if (muted) stopLocalRecording()
        _uiState.update { it.copy(isMuted = muted) }
        applyMicState()
        pcm?.sendControl(MSG_MUTE + if (muted) "1" else "0")
    }

    fun setAudioRoute(route: AudioRoute) {
        if (!state.isActive) return
        stopLocalRecording()
        if (!telecom.requestRoute(route)) audio.setRoute(route)
    }

    /** Динамик ↔ обычный маршрут (трубка / гарнитура). */
    fun toggleSpeaker() {
        val s = _uiState.value
        val target = if (s.audioRoute == AudioRoute.SPEAKER) {
            s.availableRoutes.firstOrNull { it != AudioRoute.SPEAKER } ?: return
        } else {
            AudioRoute.SPEAKER
        }
        setAudioRoute(target)
    }

    internal val neuralAudio = LiveSoundController()
    internal val pendingSoundReview = MutableStateFlow<SoundReview?>(null)

    internal fun changeSound(sound: CallSound, expectedGeneration: Int, inCall: Boolean): Boolean {
        if (generation != expectedGeneration || ManagedCallUiBridge.occupiesCallSession()) return false
        if (inCall) {
            val manager = pcm ?: return false
            if (state != CallState.CONNECTED ||
                !manager.applySound(if (sound.neural) CallSound.LIGHT else sound)) return false
            neuralAudio.stop()
        } else if (state != CallState.IDLE || pendingSoundReview.value != null) return false
        settings.sound.current = sound
        _uiState.update { it.copy(sound = sound, neuralStatus = com.dpsmpx.dpcall.webrtc.NeuralStatus.OFF) }
        if (inCall && sound.neural) startNeuralAudio()
        return true
    }

    internal fun finishSoundReview(review: SoundReview, rating: Int, next: CallSound) {
        if (review !== pendingSoundReview.value || review.generation != generation ||
            state.isActive || ManagedCallUiBridge.occupiesCallSession()) return
        settings.sound.finishReview(review.sound, rating, next)
        pendingSoundReview.value = null
        _uiState.update { it.copy(sound = next) }
    }

    fun hangup() {
        when {
            state == CallState.RINGING -> declineIncoming()
            state.isActive -> endByUser()
            else -> dismiss()
        }
    }

    private fun endByUser() {
        val current = _uiState.value
        val notAnsweredYet = !current.isIncoming &&
            (current.state == CallState.CREATING_OFFER || current.state == CallState.WAITING_FOR_ANSWER)
        pcm?.sendControl(MSG_BYE)
        leaveMissedNotice()
        sendToPeer(if (notAnsweredYet) CallMessage.CANCEL else CallMessage.BYE)
        finish(DisconnectCause.LOCAL, app.getString(R.string.call_ended), graceful = true)
    }

    /** Закрывает экран завершённого / неудачного звонка. */
    fun dismiss() {
        if (!state.isActive) {
            com.dpsmpx.dpcall.telephony.AutomaticForwardBridge.clear()
            _uiState.update { freshState() }
        }
    }

    // ------------------------------------------------------------------ внутреннее

    internal fun freshState() = CallUiState(sound = _uiState.value.sound)

    /** Сбрасывает всё от предыдущего звонка и возвращает номер нового поколения. */
    internal fun beginCall(): Int {
        releaseResources(DisconnectCause.LOCAL, graceful = false)
        pendingSoundReview.value = null
        incomingConsent.newCall()
        useFallbackRouting = false
        return generation
    }

    internal fun createPeer(gen: Int): PeerConnectionManager? {
        return try {
            val manager = PeerConnectionManager(app, useTurn = true)
            pcm = manager
            manager.createPeerConnection(PeerListener(gen), _uiState.value.sound)
            manager
        } catch (e: Throwable) {
            Log.e(TAG, "createPeer failed", e)
            fail(app.getString(R.string.error_start_call, e.message ?: e.javaClass.simpleName))
            null
        }
    }

    internal fun buildLocalSignal(): String? {
        val sdp = pendingLocalSdp ?: return null
        val manager = pcm ?: return null
        val candidates = manager.getCollectedCandidates().map { "${it.sdpMid}|${it.sdpMLineIndex}|${it.sdp}" }
        val signal = if (sdp.type == SessionDescription.Type.OFFER) {
            SignalingHelper.createOffer(sdp.description, candidates, myIdentity, callId, mySecret)
        } else {
            SignalingHelper.createAnswer(sdp.description, candidates, myIdentity, callId, mySecret)
        }
        // Свой сигнал не должен «позвонить» нам же из буфера обмена.
        signalHistory.markHandled(signal.hashCode())
        return if (peerSignalVersion >= 2) SignalCodec.compact(signal) else signal
    }

    /** Gathered routes may have changed since the call screen was first shown. */
    fun signalForSharing(compact: Boolean = false): String? {
        val signal = buildLocalSignal() ?: return null
        return if (compact) SignalCodec.compact(signal) else signal
    }

    /** У телефона сменилась сеть (Wi-Fi ↔ мобильная): старые маршруты больше не работают. */
    fun onNetworkChanged() {
        if (state != CallState.CONNECTED) return
        interruptIncomingConsent()
        AppLog.add(TAG, "default network changed during call")
        val gen = generation
        main.postDelayed({ if (gen == generation) requestIceRestart() }, 1_500)
    }

    private fun onControlMessage(message: String) {
        if (message.startsWith(com.dpsmpx.dpcall.archive.ConsentMessage.PREFIX)) {
            refreshIncomingConsent()
            incomingConsent.receive(message)
            updateIncomingConsent()
            return
        }
        if (message.startsWith(RecordingPresenceTracker.PREFIX)) {
            if (state.isActive && !_uiState.value.isReconnecting && remoteRecordingTracker.receive(message)) {
                _uiState.update { it.copy(remoteRecording = remoteRecordingTracker.current()) }
            }
            return
        }
        AppLog.add(TAG, "control in: $message")
        when {
            message == MSG_BYE -> {
                if (state.isActive) finish(DisconnectCause.REMOTE, app.getString(R.string.peer_ended), graceful = false)
            }
            message.startsWith(MSG_MUTE) -> {
                if (message.endsWith("1")) stopLocalRecording()
                _uiState.update { it.copy(isRemoteMuted = message.endsWith("1")) }
            }
        }
    }

    private fun updateIncomingConsent() {
        refreshLocalRecordingGrant()
        val snapshot = incomingConsent.snapshot()
        _uiState.update { it.copy(incomingConsent = snapshot,recordingAvailable =
            recordingEligible() && incomingConsent.isReady() && recordingPermit==null && recordingWorker==null && !preparingRecording) }
    }

    internal fun refreshIncomingConsent() {
        val s = _uiState.value
        // Initial remote SDP is signed in manual mode or carried by the authenticated
        // relay envelope. Only the current connected peer's ordered channel is used.
        incomingConsent.ready(!ManagedCallUiBridge.occupiesCallSession() && s.state == CallState.CONNECTED && !s.isReconnecting &&
            !s.isOnHold && CodeValidator.isValid(s.contactCode), pcm?.isControlChannelOpen() == true)
        updateIncomingConsent()
    }

    internal fun interruptIncomingConsent() {
        stopLocalRecording()
        incomingConsent.interrupt()
        updateIncomingConsent()
    }

    fun decideIncomingRecording(id: String, allow: Boolean) {
        refreshIncomingConsent()
        incomingConsent.decide(id, allow)
        updateIncomingConsent()
    }

    fun revokeIncomingRecording() {
        incomingConsent.revoke()
        updateIncomingConsent()
    }

    private fun recordingEligible(): Boolean {
        val s = _uiState.value
        return !ManagedCallUiBridge.occupiesCallSession() && s.state == CallState.CONNECTED && !s.isReconnecting &&
            !s.isOnHold && !s.isMuted && !s.isRemoteMuted &&
            CodeValidator.isValid(s.contactCode) && pcm?.isControlChannelOpen() == true
    }

    /** Explicit foreground request only; never start capture on a peer request. */
    internal fun requestLocalRecording(): RecordingStartPermit? {
        if (!recordingEligible() || recordingPermit != null || recordingWorker != null || preparingRecording) return null
        refreshIncomingConsent()
        if (!incomingConsent.requestOutgoing()) {
            _uiState.update { it.copy(localRecording=LocalRecordingPhase.FAILED) }
            return null
        }
        return RecordingStartPermit(generation,SystemClock::elapsedRealtime).also {
            recordingPermit = it
            _uiState.update { s->s.copy(localRecording=LocalRecordingPhase.WAITING,recordingAvailable=false,recordingDiagnostics=null) }
        }
    }

    internal fun refreshLocalRecordingGrant() {
        val permit = recordingPermit ?: return
        if (!recordingEligible() || incomingConsent.outgoingPhase() == ConsentPhase.NONE ||
            (!preparingRecording && recordingWorker==null && !permit.claimWindowOpen())) {
            stopLocalRecording(); return
        }
        incomingConsent.outgoingGrantAtMs()?.let { permit.renew(it) }
        if (recordingWorker != null || preparingRecording) {
            if(!permit.active())stopLocalRecording()
        } else if(permit.canClaim(generation)) {
            _uiState.update { it.copy(localRecording=LocalRecordingPhase.AUTH_REQUIRED) }
        }
    }

    /** Trusted foreground caller must hold live archive authorization until preparation
     * completes. The worker receives only one journal/pump, never the archive key.
     * Caller must revoke its own archive session on background/credential loss.
     */
    internal fun recordingAuthorizationToken():String? =
        recordingPermit?.takeIf{recordingEligible() && it.canClaim(generation)}?.token

    internal fun recordingAuthorizationPermit(token:String):RecordingStartPermit? =
        recordingPermit?.takeIf{it.token==token && recordingEligible() && it.canClaim(generation)}

    internal fun cancelRecordingAuthorization(token:String){
        if(recordingPermit?.token==token && recordingWorker==null)stopLocalRecording()
    }

    internal fun authorizeLocalRecording(permit: RecordingStartPermit,archive: AuthorizedArchive,
                                         durationMinutes:Int=RecordingLimits.DEFAULT_MINUTES,
                                         onPrepared:(Boolean)->Unit): Boolean {
        val duration=RecordingLimits.durationMs(durationMinutes)
        if (permit !== recordingPermit || preparingRecording || recordingWorker != null ||
            !recordingEligible() || !archive.isAuthorized() || !permit.claim(generation)) return false
        val owner = pcm ?: return false
        val gen = generation
        preparingRecording = true
        _uiState.update { it.copy(localRecording=LocalRecordingPhase.PREPARING,recordingAvailable=false) }
        scope.launch {
            var pump: RecordingPump? = null
            var attachedOk=false
            try {
                pump = withContext(Dispatchers.IO) {
                    RecordingPump(archive.prepareRecording(permit::active,SystemClock::elapsedRealtime,duration),permit.lease)
                }
                if (gen != generation || permit !== recordingPermit || !recordingEligible() ||
                    !permit.active() || !archive.isAuthorized() || pcm !== owner ||
                    !owner.attachRemoteCapture(pump)) {
                    if (permit === recordingPermit) stopLocalRecording()
                    return@launch
                }
                val attached = pump
                if(callJournalIds.size<64)callJournalIds.add(attached.journalId.toString())
                val worker = CallRecordingWorker(scope,attached,SystemClock::elapsedRealtime,
                    onActive = {
                        if (gen == generation && permit === recordingPermit && permit.active() && recordingEligible()) {
                            localRecordingPresence = RecordingPresence.ACTIVE
                            _uiState.update { it.copy(localRecording=LocalRecordingPhase.ACTIVE) }
                            publishRecordingPresence()
                        }
                    },
                    onStopping = {
                        if(permit===recordingPermit)stopLocalRecording()
                    },
                    onDiagnostics = { diagnostics ->
                        if(gen==generation || (gen+1==generation && state==CallState.ENDED))
                            _uiState.update{it.copy(recordingDiagnostics=diagnostics)}
                    },
                    onFinished = { id, failed ->
                        if (permit === recordingPermit) stopLocalRecording()
                        recordingWorker = null
                        if(gen==generation || (gen+1==generation && state==CallState.ENDED)){
                            _uiState.update { it.copy(localRecording=when{
                                id!=null && failed->LocalRecordingPhase.PARTIAL
                                id!=null->LocalRecordingPhase.SAVED
                                failed->LocalRecordingPhase.FAILED
                                else->LocalRecordingPhase.CANCELLED
                            }) }
                            if(gen==generation)updateIncomingConsent()
                        }
                    })
                recordingWorker = worker
                pump = null
                worker.start()
                attachedOk=true
            } catch (_: Exception) {
                if (permit === recordingPermit) stopLocalRecording()
            } finally {
                preparingRecording = false
                val orphan = pump
                if (orphan != null) withContext(Dispatchers.IO) { runCatching { orphan.close() } }
                if(!attachedOk && gen==generation && _uiState.value.localRecording==LocalRecordingPhase.PREPARING)
                    _uiState.update { it.copy(localRecording=LocalRecordingPhase.FAILED) }
                onPrepared(attachedOk)
                updateIncomingConsent()
            }
        }
        return true
    }

    internal fun stopLocalRecording() {
        val permit = recordingPermit
        if (permit == null) return
        recordingPermit = null
        permit?.close()
        recordingWorker?.stop()
        pcm?.detachRemoteCapture()
        incomingConsent.stopOutgoing()
        localRecordingPresence = RecordingPresence.INACTIVE
        _uiState.update { it.copy(localRecording=if(recordingWorker!=null)LocalRecordingPhase.STOPPING else LocalRecordingPhase.CANCELLED,recordingAvailable=false) }
        publishRecordingPresence()
    }

    internal fun publishRecordingPresence() {
        RecordingPresenceTracker.encode(localRecordingPresence)?.let { pcm?.sendControl(it) }
    }

    internal var loggedRoute: String? = null
    internal var bitrate = BitrateController()
    /** Последние замеры доли восполненного звука — для сглаживания индикатора слышимости. */
    internal val recentConcealment = RecentConcealment(HEARING_WINDOW)

    /** Освобождает ресурсы звонка и делает все отложенные колбэки недействительными. */
    internal fun releaseResources(telecomCause: Int, graceful: Boolean) {
        com.dpsmpx.dpcall.telephony.AutomaticForwardBridge.clear()
        generation++
        callJournalIds.clear()
        interruptIncomingConsent()
        remoteRecordingTracker.reset()
        localRecordingPresence = RecordingPresence.INACTIVE
        statsJob?.cancel()
        statsJob = null
        resendJob?.cancel()
        resendJob = null
        candidateResendJob?.cancel()
        candidateResendJob = null
        remoteIceCandidates.reset()
        candidateFlushScheduled = false
        sentCandidateCount = 0
        setupGraceScheduled = false
        missedNoticeSent = false
        loggedRoute = null
        restartJob?.cancel()
        restartJob = null
        restart = Restart.NONE
        restartSent = false
        lastRestartAt = 0L
        lastReOfferKey = 0
        lastReAnswer = null
        stopRingback()
        if (callId.isNotBlank()) {
            signalHistory.finish(callId)
            callId = ""
        }
        neuralAudio.stop()
        val manager = pcm
        pcm = null
        if (manager != null) {
            manager.releaseSound()
            manager.setMicrophoneEnabled(false)
            if (graceful) {
                // Даём «bye» уйти по data channel до закрытия соединения.
                main.postDelayed({ manager.close() }, 250)
            } else {
                manager.close()
            }
        }
        audio.stop()
        telecom.stop(telecomCause)
        pendingOffer = null
        pendingLocalSdp = null
        signalFinalized = false
        peerSignalVersion = 1
    }

    private class PeerListener(private val gen: Int) : PeerConnectionManager.Listener {
        private inline fun onMain(crossinline block: () -> Unit) {
            main.post { if (gen == generation) block() }
        }

        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) =
            onMain { CallManager.onConnectionChange(state) }

        override fun onIceGatheringComplete() = onMain {
            finalizeLocalSignal("complete")
            flushLocalCandidates()
            onRestartGathered()
        }

        override fun onLocalCandidate() = onMain { CallManager.onLocalCandidate() }

        override fun onControlMessage(message: String) = onMain { CallManager.onControlMessage(message) }

        override fun onControlChannelClosed() = onMain { interruptIncomingConsent() }

        override fun onControlChannelOpen() = onMain {
            if (_uiState.value.isMuted) pcm?.sendControl(MSG_MUTE + "1")
            refreshIncomingConsent()
            publishRecordingPresence()
        }
    }

    private val telecomListener = object : TelecomBridge.Listener {
        override fun onTelecomAnswer() {
            main.post {
                if (state == CallState.RINGING && !acceptIncoming()) {
                    // Без доступа к микрофону ответить с гарнитуры нельзя — откроем приложение.
                    CallNotifications.openApp(app, answer = true)
                }
            }
        }

        override fun onTelecomDisconnect() {
            main.post {
                when {
                    state == CallState.RINGING -> declineIncoming()
                    state.isActive -> endByUser()
                }
            }
        }

        override fun onTelecomHold(onHold: Boolean) {
            main.post {
                if (!state.isActive || _uiState.value.isOnHold == onHold) return@post
                if (onHold) interruptIncomingConsent()
                _uiState.update { it.copy(isOnHold = onHold) }
                applyMicState()
                pcm?.setRemoteAudioEnabled(!onHold)
            }
        }

        override fun onTelecomRoutes(current: AudioRoute?, available: List<AudioRoute>) {
            main.post {
                if (!state.isActive) return@post
                if(current != null && current != _uiState.value.audioRoute) {
                    pcm?.resetSoundHistory()
                    stopLocalRecording()
                }
                _uiState.update {
                    it.copy(
                        audioRoute = current ?: it.audioRoute,
                        availableRoutes = available.ifEmpty { it.availableRoutes }
                    )
                }
            }
        }

        override fun onTelecomMuted(muted: Boolean) {
            main.post { if (_uiState.value.isMuted != muted) setMuted(muted) }
        }

        override fun onTelecomUnavailable() {
            main.post {
                if (!state.isActive) return@post
                useFallbackRouting = true
                ensureFallbackRouting()
            }
        }
    }
}
