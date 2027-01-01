package com.dpsmpx.dpcall.ui

import com.dpsmpx.dpcall.R
import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.internetWindow
import com.dpsmpx.dpcall.call.ListenService
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.call.SignalResult
import com.dpsmpx.dpcall.data.AppSettings
import com.dpsmpx.dpcall.signaling.SignalCodec
import com.dpsmpx.dpcall.ui.call.CallScreen
import com.dpsmpx.dpcall.ui.home.HomeScreen
import com.dpsmpx.dpcall.ui.home.HomeViewModel
import com.dpsmpx.dpcall.update.UpdateChecker
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val startupPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    private val outgoingEpoch = com.dpsmpx.dpcall.archive.RouteActionEpoch()
    private var outgoingPermissionPending = false
    private var pendingMicAction: (() -> Unit)? = null
    private val micPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (outgoingPermissionPending) {
            outgoingPermissionPending = false
            if (granted) Toast.makeText(this, R.string.route_mic_retry, Toast.LENGTH_LONG).show()
            else Toast.makeText(this, R.string.mic_required, Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(this, getString(R.string.mic_required), Toast.LENGTH_LONG).show()
        }
    }

    /** Та же модель, что у главного экрана: через неё открываются диалоги по внешним действиям. */
    private val homeViewModel: HomeViewModel by viewModels()

    /** Отметка времени содержимого буфера, которое мы уже проверяли. */
    private var lastClipTimestamp = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CallManager.init(this)
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) internetWindow.foreground(true)
            if (event == Lifecycle.Event.ON_PAUSE) internetWindow.foreground(false)
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
                outgoingEpoch.invalidate()
                com.dpsmpx.dpcall.telephony.AutomaticForwardBridge.clear()
            }
        })
        enableEdgeToEdge()
        // При самом первом запуске сначала показываем инструкцию; разрешения — после неё.
        if (savedInstanceState == null && AppSettings.get(this).onboardingShown.value) {
            requestStartupPermissions()
        }

        setContent {
            DPCallTheme {
                val call by CallManager.uiState.collectAsStateWithLifecycle()
                Crossfade(targetState = call.state != CallState.IDLE, label = "screen") { inCall ->
                    if (inCall) {
                        val ring = CallManager.generation
                        CallScreen(
                            state = call,
                            onAccept = { answerRing(ring) },
                            onMinimize = { moveTaskToBack(true) }
                        )
                    } else {
                        HomeScreen(
                            onOnboardingDone = { requestStartupPermissions() },
                            onCall = { contact -> startPeer(contact, false) },
                            onRoutedCall = { contact -> startPeer(contact, true) },
                            canStartPeer = { pendingMicAction == null && !outgoingPermissionPending },
                            onAnswerOffer = { raw, onResult ->
                                withMicPermission { onResult(CallManager.handleSignal(raw, autoAccept = true)) }
                            }
                        )
                    }
                }
                if (!call.state.isActive) {
                    com.dpsmpx.dpcall.ui.call.SoundReviewPrompt()
                    com.dpsmpx.dpcall.telephony.SimReviewPrompt()
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                CallManager.uiState.collect { applyWindowMode(it.state) }
            }
        }
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // С экрана запуск фонового сервиса всегда разрешён — даже если из фона не удалось.
        ListenService.sync(this)
        RelaySignaling.reconnectNow()
        // Не чаще раза в сутки и только если проверка не выключена в настройках.
        lifecycleScope.launch { UpdateChecker.checkIfDue(applicationContext) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_ADD_CONTACT -> {
                // Чужое приложение может прислать это действие, но оно лишь показывает карточку:
                // позвонить или сохранить контакт можно только нажатием самого пользователя.
                val code = intent.getStringExtra(EXTRA_CODE)?.take(MAX_EXTRA_CHARS)?.let(CodeValidator::extract)
                intent.removeExtra(EXTRA_CODE)
                intent.action = Intent.ACTION_MAIN
                if (code != null && !CallManager.uiState.value.state.isActive) homeViewModel.onCodeFound(code)
            }
            ACTION_SHOW_LOG, ACTION_CALL_BACK -> {
                val callBack = intent.action == ACTION_CALL_BACK
                val code = intent.getStringExtra(EXTRA_CODE)?.take(MAX_EXTRA_CHARS)
                // Звонок начинаем только по действию из собственного уведомления.
                val trusted = intent.getStringExtra(EXTRA_INTENT_TOKEN) == AppSettings.get(this).intentToken
                intent.action = Intent.ACTION_MAIN
                intent.removeExtra(EXTRA_INTENT_TOKEN)
                intent.removeExtra(EXTRA_CODE)
                intent.removeExtra(EXTRA_NAME)
                intent.data=null
                // Only our own notification requests missed filtering; opening never marks all as read.
                homeViewModel.showCallLog(missed=trusted&&!callBack)
                if (callBack && trusted && code != null && CodeValidator.isValid(code) &&
                    !CallManager.uiState.value.state.isActive
                ) {
                    // Show an explicit contact card, never initiate a call from a notification.
                    homeViewModel.onCodeFound(code)
                }
            }
        }
        if (intent?.action == ACTION_ANSWER) {
            // Действие одноразовое: не повторяем его при пересоздании Activity.
            intent.action = ACTION_SHOW_CALL
            // Activity экспортирована (это главный экран), поэтому действию «принять» верим,
            // только если его прислало наше собственное уведомление.
            val trusted = intent.getStringExtra(EXTRA_ANSWER_TOKEN) == CallManager.answerToken
            intent.removeExtra(EXTRA_ANSWER_TOKEN)
            val ring = intent.getIntExtra(EXTRA_RING, -1)
            intent.removeExtra(EXTRA_RING)
            if (trusted) answerRing(ring)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Буфер обмена доступен только приложению в фокусе.
        if (hasFocus) checkClipboardForSignal()
    }

    /**
     * Если пользователь скопировал в мессенджере приглашение или ответ и вернулся
     * в приложение — подхватываем код сами, без ручной вставки.
     */
    private fun checkClipboardForSignal() {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val description = clipboard.primaryClipDescription ?: return
            if (description.label == CLIP_LABEL) return // это мы сами скопировали
            val timestamp = description.timestamp
            if (timestamp == lastClipTimestamp) return
            lastClipTimestamp = timestamp

            val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
            if (text.length > SignalCodec.MAX_SIGNAL_CHARS * 2) return
            if (!SignalCodec.looksLikeSignal(SignalCodec.extract(text) ?: return)) return
            when (CallManager.handleSignal(text, auto = true)) {
                SignalResult.AnswerApplied ->
                    Toast.makeText(this, getString(R.string.answer_received), Toast.LENGTH_SHORT).show()
                else -> {}
            }
        } catch (e: Exception) {
            // Буфер недоступен — пользователь вставит код вручную.
        }
    }

    private fun applyWindowMode(state: CallState) {
        val ringing = state == CallState.RINGING
        val active = state.isActive
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(active)
            setTurnScreenOn(ringing)
        } else {
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (active) window.addFlags(flags) else window.clearFlags(flags)
        }
        if (ringing) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        volumeControlStream =
            if (active && !ringing) AudioManager.STREAM_VOICE_CALL else AudioManager.USE_DEFAULT_STREAM_TYPE
    }

    private fun startPeer(contact: com.dpsmpx.dpcall.domain.Contact, routed: Boolean) {
        if (pendingMicAction != null || outgoingPermissionPending ||
            !com.dpsmpx.dpcall.telephony.RouteForeground.isAllowed(this,lifecycle) ||
            !CodeValidator.isValid(contact.code)) return
        val epoch = outgoingEpoch.capture()
        val generation = CallManager.generation
        val expected = if (routed) com.dpsmpx.dpcall.archive.PhonePeerLink(contact.code,contact.createdAt) else null
        lifecycleScope.launch {
            try {
                val peers = com.dpsmpx.dpcall.data.ContactsRepository(applicationContext).getAllStrict()
                val identities = peers.map { com.dpsmpx.dpcall.archive.PhonePeerLink(it.code,it.createdAt) }
                val mode = expected?.let { com.dpsmpx.dpcall.telephony.ContactRoutePreferences(this@MainActivity).effective(it) }
                val carrier = com.dpsmpx.dpcall.carrier.CarrierTransport
                val allowed = com.dpsmpx.dpcall.archive.OutgoingPeerRoutePolicy.allowed(contact.code,expected,identities,mode,
                    CallManager.uiState.value.state == CallState.IDLE &&
                        CallManager.generation == generation &&
                        !com.dpsmpx.dpcall.telephony.ManagedCallUiBridge.occupiesCallSession(),
                    com.dpsmpx.dpcall.telephony.RouteForeground.isAllowed(this@MainActivity,lifecycle),
                    outgoingEpoch.valid(epoch),
                    !carrier.active || (carrier.ready && contact.code.equals(carrier.status.value.peerCode,ignoreCase=true)))
                if (!allowed || pendingMicAction != null || outgoingPermissionPending) {
                    Toast.makeText(this@MainActivity,R.string.route_changed,Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (!CallManager.hasMicPermission()) {
                    outgoingPermissionPending = true
                    runCatching { micPermission.launch(Manifest.permission.RECORD_AUDIO) }.onFailure {
                        outgoingPermissionPending = false
                        Toast.makeText(this@MainActivity,R.string.mic_required,Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                val name = if (expected == null) contact.name else peers.single { it.code == expected.code && it.createdAt == expected.createdAt }.name
                outgoingEpoch.invalidate()
                CallManager.startOutgoing(name,contact.code)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(this@MainActivity,R.string.route_changed,Toast.LENGTH_SHORT).show() }
        }
    }

    private fun answerRing(ring: Int) {
        fun current() = CallManager.generation == ring && CallManager.uiState.value.state == CallState.RINGING
        if (current()) withMicPermission { if (current()) CallManager.acceptIncoming() }
    }

    private fun withMicPermission(action: () -> Unit) {
        if (outgoingPermissionPending || pendingMicAction != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingMicAction = action
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestStartupPermissions() {
        val needed = mutableListOf<String>()
        fun want(permission: String) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                needed += permission
            }
        }
        want(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) want(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) want(Manifest.permission.POST_NOTIFICATIONS)
        if (needed.isNotEmpty()) startupPermissions.launch(needed.toTypedArray())
    }

    companion object {
        const val ACTION_ANSWER = "com.dpsmpx.dpcall.action.ANSWER"
        const val ACTION_SHOW_CALL = "com.dpsmpx.dpcall.action.SHOW_CALL"
        /** Открыть «Новый контакт» с кодом из [EXTRA_CODE] (из «Поделиться»). */
        const val ACTION_ADD_CONTACT = "com.dpsmpx.dpcall.action.ADD_CONTACT"
        /** Открыть журнал (нажатие на уведомление о пропущенном). */
        const val ACTION_SHOW_LOG = "com.dpsmpx.dpcall.action.SHOW_LOG"
        /** Перезвонить на [EXTRA_CODE]; выполняется только с верным [EXTRA_INTENT_TOKEN]. */
        const val ACTION_CALL_BACK = "com.dpsmpx.dpcall.action.CALL_BACK"
        const val EXTRA_CODE = "com.dpsmpx.dpcall.extra.CODE"
        const val EXTRA_NAME = "com.dpsmpx.dpcall.extra.NAME"
        const val EXTRA_INTENT_TOKEN = "com.dpsmpx.dpcall.extra.INTENT_TOKEN"
        private const val MAX_EXTRA_CHARS = 200
        const val EXTRA_RING = "com.dpsmpx.dpcall.extra.RING"
        const val EXTRA_ANSWER_TOKEN = "com.dpsmpx.dpcall.extra.ANSWER_TOKEN"

        /** Метка наших собственных записей в буфере обмена. */
        const val CLIP_LABEL = "DP Call signal"
    }
}
