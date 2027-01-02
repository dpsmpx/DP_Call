// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.ui.call.*
import com.dpsmpx.dpcall.webrtc.*

@Composable
internal fun simLabel(profile: SimProfile): String = when {
    profile.pcm != null -> soundName(profile.pcm)
    profile.oem.isEmpty() -> stringResource(R.string.sim_system)
    else -> profile.oem.joinToString(" + ") { if (it==OemVoice.FLUENCE) "Fluence" else "HD Voice" }
}

@Composable
internal fun simStatus(view: SimDisplay): String = when (view.status) {
    SimStatus.SYSTEM -> stringResource(R.string.sim_system)
    SimStatus.CHECKING -> stringResource(R.string.sim_checking)
    SimStatus.READY -> stringResource(R.string.sim_ready)
    SimStatus.NO_PATH -> stringResource(when (view.reason) {
        1 -> R.string.sim_card
        2 -> R.string.sim_session
        3 -> R.string.sim_no_pcm
        4 -> R.string.sim_driver
        else -> R.string.sim_no_pcm
    })
    SimStatus.STARTING -> stringResource(R.string.sim_starting)
    SimStatus.OEM -> stringResource(R.string.sim_oem_active,simLabel(view.active))
    SimStatus.LIVE -> stringResource(R.string.sim_live,simLabel(view.active))
    SimStatus.MODEL -> stringResource(R.string.sim_model)
    SimStatus.HOT -> stringResource(R.string.sim_hot)
    SimStatus.SLOW -> stringResource(R.string.sim_slow)
    SimStatus.ROOT_DENIED -> stringResource(R.string.sim_denied)
    SimStatus.FAILED -> stringResource(R.string.sim_failed)
    SimStatus.RESTORE -> stringResource(R.string.sim_restore)
}

@Composable
internal fun SimSoundPanel(view: SimDisplay, dismiss: () -> Unit) {
    val context = LocalContext.current
    val target = view.target
    var consent by remember(target) { mutableStateOf(false) }
    var pending by remember(target) { mutableStateOf<SimProfile?>(null) }
    fun start(profile: SimProfile?, root: Boolean) {
        if (target == null) return
        if (root) { pending=profile; consent=true }
        else SimSound.request(context,target,false,profile)
    }
    if (consent && target!=null) {
        DpDialog(onDismissRequest={consent=false}, title={Text(stringResource(if (pending==null) R.string.sim_root else R.string.sim_apply_root))},
            text={Text(stringResource(if (pending==null) R.string.sim_consent_probe else R.string.sim_consent_live))},
            confirmButton={TextButton(onClick={
                consent=false
                SimSound.request(context,target,true,pending)
            }) {Text(stringResource(R.string.sim_allow_once))}},
            dismissButton={TextButton(onClick={consent=false}){Text(stringResource(R.string.cancel))}})
        return
    }
    val saved = remember(target) { SimProfile.decode(context.simPrefs().getInt("mode",0)) }
    var features by remember(target,view.oem.keys) { mutableStateOf(saved.oem.intersect(view.oem.keys)) }
    var sound by remember(target,view.mask) {
        val selected = saved.pcm ?: CallSound.LIGHT
        val off = SoundChannel(NoiseLevel.OFF)
        mutableStateOf(when (view.mask) {
            SIM_RX -> selected.copy(microphone=off)
            SIM_TX -> selected.copy(incoming=off)
            else -> selected
        })
    }
    var custom by remember(target) { mutableStateOf(false) }
    val busy = view.status == SimStatus.CHECKING || view.status == SimStatus.STARTING
    DpDialog(
        bodyScrolls = true, onDismissRequest=dismiss,title={Text(stringResource(R.string.sim_sound))},
        text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(if (target==null) stringResource(R.string.sim_restricted) else simStatus(view),
                    Modifier.semantics { liveRegion=LiveRegionMode.Polite },color=MaterialTheme.colorScheme.primary)
                if (view.status != SimStatus.LIVE)
                    Text(stringResource(R.string.wave_sim_requirement), style = MaterialTheme.typography.bodySmall)
                if (target!=null) {
                    OutlinedButton(onClick={start(SimProfile(),false)},modifier=Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sim_system))
                    }
                    if (view.oem.isNotEmpty()) {
                        Text(stringResource(R.string.sim_oem_note),style=MaterialTheme.typography.bodySmall)
                        for ((f,already) in view.oem) {
                            val label = stringResource(if (f==OemVoice.FLUENCE) R.string.sim_fluence else R.string.sim_hd)
                            SoundCheck(if (already) stringResource(R.string.sim_already,label) else label, f in features) {
                                features=if (it) features+f else features-f
                            }
                        }
                        Button(onClick={start(SimProfile(oem=features),false)},enabled=!busy && features.isNotEmpty(),
                            modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.sim_oem_apply)) }
                    }
                    if (view.mask!=0) {
                        HorizontalDivider(Modifier.padding(vertical=8.dp))
                        Text(stringResource(when(view.mask) {
                            SIM_RX -> R.string.sim_rx
                            SIM_TX -> R.string.sim_tx
                            else -> R.string.sim_duplex
                        }),style=MaterialTheme.typography.titleMedium)
                        Text(stringResource(if (view.installed) R.string.sim_pcm_note else R.string.sim_need_model),
                            style=MaterialTheme.typography.bodySmall)
                        fun possible(s: CallSound) = s.simMask()!=0 && s.simMask() and view.mask == s.simMask() &&
                            (!s.neural || view.installed)
                        if (view.mask==3) Column(Modifier.selectableGroup()) {
                            for (s in listOf(CallSound.LIGHT,CallSound.STRONG,CallSound.BALANCED,CallSound.MAXIMUM))
                                SoundOption(soundName(s),sound==s,possible(s)) { sound=s }
                        }
                        if (view.mask==3) TextButton(onClick={custom=!custom}) {Text(stringResource(R.string.rn_channels))}
                        if (custom || view.mask!=3) {
                            if (view.mask and SIM_TX != 0) ChannelEditor(stringResource(R.string.microphone),sound.microphone,view.installed) {
                                sound=sound.copy(microphone=it)
                            }
                            if (view.mask and SIM_RX != 0) ChannelEditor(stringResource(R.string.sound_incoming),sound.incoming,view.installed) {
                                sound=sound.copy(incoming=it)
                            }
                        }
                        Button(onClick={start(SimProfile(pcm=sound),view.root)},enabled=!busy && possible(sound),
                            modifier=Modifier.fillMaxWidth()) {
                            Text(stringResource(if(view.root) R.string.sim_apply_root else R.string.sound_apply))
                        }
                    }
                    if (view.active.code==0) {
                        TextButton(enabled=!busy,onClick={start(null,false)}) { Text(stringResource(R.string.sim_retry)) }
                        if (!view.root || view.status==SimStatus.ROOT_DENIED)
                            TextButton(enabled=!busy,onClick={start(null,true)}) { Text(stringResource(R.string.sim_root)) }
                    }
                }
            }
        },confirmButton={TextButton(onClick=dismiss) {Text(stringResource(R.string.close))}})
}

@Composable
internal fun SimReviewPrompt() {
    val review by SimSound.review.collectAsStateWithLifecycle()
    val trial = review ?: return
    val managed by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
    if (managed.owner!=null) return
    val context = LocalContext.current
    var rating by remember(trial) { mutableIntStateOf(0) }
    var selected by remember(trial) { mutableStateOf(trial.profile) }
    fun finish(answer: Int, next: SimProfile) {
        if (ManagedCallUiBridge.occupiesCallSession() || !SimSound.review.compareAndSet(trial,null)) return
        val edit = context.simPrefs().edit().putInt("review_${trial.profile.code}",answer)
        edit.putInt("mode",next.code)
        edit.apply()
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest={finish(0,trial.profile)},title={Text(stringResource(R.string.sim_review))},
        text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.sound_tried,simLabel(trial.profile)))
                Column(Modifier.selectableGroup()) {
                    listOf(R.string.sound_good,R.string.sound_background,R.string.sound_unclear,
                        R.string.sound_mic_problem).forEachIndexed { index, label ->
                        SoundOption(stringResource(label),rating==index+1,true) { rating=index+1 }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical=8.dp))
                Text(stringResource(R.string.sim_next),style=MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    for (profile in trial.choices) SoundOption(simLabel(profile),selected==profile,true) {
                        selected=profile
                    }
                }
                Text(stringResource(R.string.sim_review_note),style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={TextButton(onClick={finish(rating,selected)}){Text(stringResource(R.string.sound_save))}},
        dismissButton={TextButton(onClick={finish(0,trial.profile)}){Text(stringResource(R.string.sound_skip))}})
}

@Composable
internal fun SimSettingsReport() {
    val context = LocalContext.current
    var report by remember { mutableStateOf<Map<OemVoice,Boolean>>(emptyMap()) }
    var saved by remember { mutableStateOf(SimProfile.decode(context.simPrefs().getInt("mode",0))) }
    LaunchedEffect(Unit) {
        report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val audio = context.getSystemService(android.media.AudioManager::class.java)
            OemVoice.entries.mapNotNull { f -> audio?.oemRead(f)?.let { f to it } }.toMap()
        }
    }
    Text("${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}")
    Text(stringResource(R.string.sim_preference,simLabel(saved)))
    var warning by remember { mutableStateOf(context.simPrefs().getBoolean("restore_warning",false)) }
    if (warning) {
        Text(stringResource(R.string.sim_restore),color=MaterialTheme.colorScheme.error)
        TextButton(onClick={
            context.simPrefs().edit().remove("restore_warning").apply()
            warning=false
        }) { Text(stringResource(R.string.close)) }
    }
    for ((f,enabled) in report) {
        val feature = stringResource(if (f==OemVoice.FLUENCE) R.string.sim_fluence else R.string.sim_hd)
        Text(stringResource(if (enabled) R.string.sim_already else R.string.sim_detected,feature))
    }
    if (saved.code!=0) TextButton(onClick={
        context.simPrefs().edit().putInt("mode",0).apply()
        saved=SimProfile()
    }) { Text(stringResource(R.string.sim_back)) }
}
