// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import com.dpsmpx.dpcall.archive.ManagedAudioKind
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal enum class SimStatus { SYSTEM, CHECKING, READY, NO_PATH, STARTING, OEM, LIVE, MODEL,
    HOT, SLOW, FAILED, ROOT_DENIED, RESTORE }
internal data class SimProfile(val oem: Set<OemVoice> = emptySet(), val pcm: CallSound? = null) {
    val code get() = pcm?.let { 4 + it.code } ?: oem.sumOf { 1 shl it.ordinal }
    companion object {
        fun decode(code: Int) = when (code) {
            in 1..3 -> SimProfile(OemVoice.entries.filter { code and (1 shl it.ordinal) != 0 }.toSet())
            in 5..67 -> SimProfile(pcm = CallSound.decode(code-4,true))
            else -> SimProfile()
        }
    }
}
internal data class SimDisplay(val target: SimTarget? = null, val status: SimStatus = SimStatus.SYSTEM,
    val oem: Map<OemVoice,Boolean> = emptyMap(), val mask: Int = 0, val root: Boolean = false,
    val active: SimProfile = SimProfile(), val installed: Boolean = false, val reason: Int = 0,
    val waves: com.dpsmpx.dpcall.audio.CallWaves? = null)
/** Keep only profile codes for the survey, never a route, caller, or root grant. */
internal data class SimTrial(val id: UUID, val profile: SimProfile, val choices: List<SimProfile>)

internal fun SimDisplay.trialFor(call: UUID): SimTrial? {
    if (status !in setOf(SimStatus.OEM,SimStatus.LIVE) || active.code==0) return null
    val choices = linkedSetOf(active, SimProfile())
    for (feature in oem.keys) choices += SimProfile(setOf(feature))
    if (oem.size>1) choices += SimProfile(oem.keys.toSet())
    if (mask==3) {
        for (preset in listOf(CallSound.LIGHT,CallSound.STRONG,CallSound.BALANCED,CallSound.MAXIMUM)) {
            if (!preset.neural || installed) choices += SimProfile(pcm=preset)
        }
    }
    return SimTrial(call,active,choices.toList())
}

internal fun Context.simPrefs() = getSharedPreferences("sim_voice_v1", Context.MODE_PRIVATE)

@Suppress("DEPRECATION")
internal fun AudioManager.oemRead(f: OemVoice): Boolean? =
    runCatching { f.read(getParameters(f.key)) }.getOrNull()

/** Service lifetime, independent of the call activity and its configuration changes.
 * Root access is ephemeral and always requires an explicit foreground action. */
internal object SimSound {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val exclusive = Mutex()
    private var watch: Job? = null
    private var work: Job? = null
    @Volatile private var owner: UUID? = null
    private var eligible: (UUID) -> Boolean = { false }
    private var trial: SimTrial? = null
    private val mutable = MutableStateFlow(SimDisplay())
    val state = mutable.asStateFlow()
    val review = MutableStateFlow<SimTrial?>(null)
    private fun current(): SimTarget? = simTarget(ManagedCallUiBridge.state.value,
        CallManager.uiState.value.state == CallState.IDLE)?.takeIf { it.owner == owner }

    fun bind(context: Context, token: UUID, valid: (UUID) -> Boolean) {
        watch?.cancel()
        stop()
        review.value = null
        trial = null
        owner = token
        eligible = valid
        val app = context.applicationContext
        watch = scope.launch {
            combine(ManagedCallUiBridge.state, CallManager.uiState.map { it.state }.distinctUntilChanged()) { _,_ -> current() }
                .collect { proposed ->
                    val target = proposed?.takeIf { it==current() && valid(it.id) }
                    val calls = ManagedCallUiBridge.state.value.calls
                    if (calls.size > 1 || calls.any { it.id != trial?.id }) trial = null
                    if (mutable.value.target == target) return@collect
                    stop()
                    if (target != null) {
                        mutable.value = SimDisplay(target)
                        val saved = SimProfile.decode(app.simPrefs().getInt("mode",0))
                        // Never resume a privileged connection after a hold, mute or route change.
                        request(app,target,false,saved.takeIf { it.oem.isNotEmpty() })
                    }
                }
        }
    }
    // A Telecom details update can change the underlying account without changing
    // the public snapshot. Revoke the session even when StateFlow deduplicates it.
    fun revalidate(token: UUID) {
        if (owner!=token) return
        val target = mutable.value.target ?: return
        if (!eligible(target.id)) {
            stop()
            trial = null
        }
    }

    fun release(context: Context, token: UUID) {
        if (owner != token) return
        watch?.cancel()
        watch = null
        owner = null
        eligible = { false }
        stop()
        review.value = trial?.takeUnless { context.simPrefs().contains("review_${it.profile.code}") }
        trial = null
    }
    private fun stop() {
        work?.cancel()
        work = null
        mutable.value = SimDisplay()
    }

    fun request(context: Context, target: SimTarget, root: Boolean, profile: SimProfile?) {
        if (current() != target || !eligible(target.id) || mutable.value.target != target) return
        val app = context.applicationContext
        val old = mutable.value
        if (profile?.pcm != null && (old.root != root || profile.pcm.simMask() and old.mask != profile.pcm.simMask())) return
        if (root && profile != null && profile.pcm == null) return
        work?.cancel()
        trial = null
        val base = if (profile == null) SimDisplay(target,SimStatus.CHECKING,root=root)
            else old.copy(status=SimStatus.STARTING,active=SimProfile(),waves=null)
        mutable.value = base
        if (profile?.code == 0) app.simPrefs().edit().putInt("mode",0).apply()
        work = scope.launch {
            val job = coroutineContext.job
            val power = app.getSystemService(PowerManager::class.java)
            val audio = app.getSystemService(AudioManager::class.java)
            fun valid() = job.isActive && current() == target
            fun post(next: SimDisplay) {
                scope.launch report@{
                    if (work !== job || current()!=target || job.isCancelled) return@report
                    mutable.value = next
                    trial = next.trialFor(target.id)
                    if (trial!=null) app.simPrefs().edit().putInt("mode",next.active.code).apply()
                }
            }
            fun hot() = android.os.Build.VERSION.SDK_INT >= 29 &&
                runCatching { power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE }.getOrDefault(false)
            withContext(Dispatchers.IO) {
                exclusive.withLock {
                    if (!valid()) return@withLock
                    var view = base
                    val lease = OemLease(audio::oemRead) { audio.setParameters(it) }
                    var port: SimPort? = null
                    var model: NeuralSession? = null
                    var frames: SimFrames? = null
                    var failure = SimStatus.FAILED
                    try {
                        val features = OemVoice.entries.filter {
                            it != OemVoice.FLUENCE || target.kind == ManagedAudioKind.EARPIECE
                        }.mapNotNull { f -> audio.oemRead(f)?.let { f to it } }.toMap()
                        val store = RnnoiseWeights(app.noBackupFilesDir)
                        view = base.copy(oem=features, installed=RnnoisePreview.supported && store.present())
                        if (profile != null && profile.pcm == null) {
                            if (profile.oem.isEmpty()) {
                                post(view.copy(status=SimStatus.SYSTEM))
                                return@withLock
                            }
                            if (!features.keys.containsAll(profile.oem) || !lease.enable(profile.oem,::valid)) {
                                post(view.copy(status=SimStatus.FAILED))
                                return@withLock
                            }
                            post(view.copy(status=SimStatus.OEM,active=profile))
                            while (valid()) {
                                delay(1000)
                                if (profile.oem.any { audio.oemRead(it) != true }) {
                                    post(view.copy(status=SimStatus.FAILED))
                                    break
                                }
                            }
                            return@withLock
                        }
                        val sound = profile?.pcm
                        if (sound != null) {
                            if (hot()) {
                                post(view.copy(status=SimStatus.HOT))
                                return@withLock
                            }
                            if (sound.neural) {
                                failure = SimStatus.MODEL
                                check(view.installed)
                                model = NeuralSession.open(store,sound)
                            }
                            frames = SimFrames(sound,model)
                        }
                        failure = if (root) SimStatus.ROOT_DENIED else SimStatus.NO_PATH
                        if (!valid()) return@withLock
                        val link = SimPort(app.applicationInfo.nativeLibraryDir,root)
                        port = link
                        val ready = AtomicBoolean()
                        val overheated = AtomicBoolean()
                        // A blocking read from su is not coroutine-cancellable. Destroy it
                        // from a separate worker on revocation, timeout or overheating.
                        val guard = launch(Dispatchers.IO) {
                            val end = System.nanoTime() + (if (root) 20L else 3L)*1_000_000_000L
                            try {
                                while (valid()) {
                                    delay(100)
                                    if (!ready.get() && System.nanoTime()>end) break
                                    if (sound!=null && hot()) { overheated.set(true); break }
                                }
                            } finally { link.close() }
                        }
                        try {
                            val mask = link.hello()
                            view = view.copy(mask=mask,reason=link.unavailable)
                            if (frames == null || mask == 0 || frames.mask and mask != frames.mask) {
                                post(view.copy(status=if (mask == 0) SimStatus.NO_PATH else if(frames!=null) SimStatus.FAILED else SimStatus.READY))
                                return@withLock
                            }
                            failure = SimStatus.FAILED
                            val live = view.copy(status=SimStatus.LIVE,active=checkNotNull(profile),waves=frames.waves)
                            val reason = link.stream(frames,::valid) {
                                ready.set(true)
                                post(live)
                            }
                            if (reason == NeuralStatus.OVERLOAD) post(view.copy(status=SimStatus.SLOW))
                        } catch (e: Exception) {
                            if (overheated.get()) failure=SimStatus.HOT
                            throw e
                        } finally { guard.cancel() }
                    } catch (e: CancellationException) { throw e }
                    catch (_: OutOfMemoryError) { post(view.copy(status=SimStatus.MODEL)) }
                    catch (_: UnsatisfiedLinkError) { post(view.copy(status=SimStatus.MODEL)) }
                    catch (_: Exception) { post(view.copy(status=failure)) }
                    finally {
                        runCatching { port?.close() }
                        frames?.clear()
                        model?.retire()
                        if (!lease.restore()) {
                            app.simPrefs().edit().putBoolean("restore_warning",true).apply()
                            post(view.copy(status=SimStatus.RESTORE))
                        }
                    }
                }
            }
        }
    }
}
