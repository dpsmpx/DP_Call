// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.PageTitle
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.app.KeyguardManager
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.SystemClock
import android.os.PowerManager
import kotlinx.coroutines.delay
import java.util.UUID
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.webrtc.CallState
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Non-exported screen. The capability report works now; managed call controls
 * only appear for genuine live calls delivered by a bound service. */
class ManagedCallsActivity:ComponentActivity(){
    private var locked by mutableStateOf(true)
    private var watchingLock=false
    private var entryGeneration by mutableIntStateOf(0)
    private var resumeGeneration by mutableIntStateOf(0)
    private val lockReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            if(intent?.action==Intent.ACTION_SCREEN_OFF)locked=true else refreshLock()
        }
    }
    private fun refreshLock(){
        // isKeyguardLocked also hides details on non-secure swipe lock screens.
        locked=runCatching{getSystemService(PowerManager::class.java)?.isInteractive!=true||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false}.getOrDefault(true)
    }
    override fun onStart(){
        super.onStart()
        ContextCompat.registerReceiver(this,lockReceiver,IntentFilter().apply{
            addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_USER_PRESENT)
        },ContextCompat.RECEIVER_NOT_EXPORTED)
        watchingLock=true
        refreshLock()
    }
    override fun onResume(){
        super.onResume()
        simWindow.foreground(true)
        refreshLock()
        if(ExperimentalDialer.enabled)ManagedCallNotifications.ensureChannels(this)
        resumeGeneration++
    }
    override fun onPause() {
        simWindow.foreground(false)
        super.onPause()
    }
    override fun onStop(){
        if(watchingLock){unregisterReceiver(lockReceiver);watchingLock=false}
        locked=true
        super.onStop()
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        refreshLock()
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        refreshLock()
        if(!updateLockscreen(intent)){finish();return}
        setContent{DPCallTheme{Content()}}
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent);entryGeneration++
        refreshLock()
        if(!updateLockscreen(intent))finish()
    }
    private fun scopedEntryAllowed(intent:Intent,snapshot:ManagedCallUiSnapshot):Boolean{
        val scoped=intent.hasExtra(ManagedCallNotifications.OWNER)||intent.hasExtra(ManagedCallNotifications.CALL)
        if(!scoped)return true
        val token=runCatching{UUID.fromString(intent.getStringExtra(ManagedCallNotifications.OWNER))}.getOrNull()
        val id=runCatching{UUID.fromString(intent.getStringExtra(ManagedCallNotifications.CALL))}.getOrNull()
        return ManagedCallPresentation.screenAllowed(snapshot.owner,snapshot.calls,token,id)
    }
    private fun updateLockscreen(intent:Intent):Boolean{
        val token=runCatching{UUID.fromString(intent.getStringExtra(ManagedCallNotifications.OWNER))}.getOrNull()
        val id=runCatching{UUID.fromString(intent.getStringExtra(ManagedCallNotifications.CALL))}.getOrNull()
        val snapshot=ManagedCallUiBridge.state.value
        val scoped=intent.hasExtra(ManagedCallNotifications.OWNER)||intent.hasExtra(ManagedCallNotifications.CALL)
        val allowed=scopedEntryAllowed(intent,snapshot)
        val show=allowed&&scoped&&ManagedCallPresentation.mayShowLocked(snapshot.owner,snapshot.calls,token,id)
        val wake=show&&ManagedCallPresentation.mayWakeScreen(snapshot.owner,snapshot.calls,token,id)
        if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(show);setTurnScreenOn(wake)}
        else {
            @Suppress("DEPRECATION")
            val showFlag=WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
            @Suppress("DEPRECATION")
            val wakeFlag=WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if(show)window.addFlags(showFlag)else window.clearFlags(showFlag)
            if(wake)window.addFlags(wakeFlag)else window.clearFlags(wakeFlag)
        }
        return allowed
    }
    @Composable private fun Content(){
        val state by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
        val peer by CallManager.uiState.collectAsStateWithLifecycle()
        val audioAllowed=ManagedCallPresentation.audioAllowed(state.calls,peer.state==CallState.IDLE)
        val setupVisible=ManagedCallPresentation.setupVisible(state.calls,locked,state.owner)
        val orderedCalls=remember(state.calls){ManagedCallPresentation.ordered(state.calls)}
        val trial by SimSound.review.collectAsStateWithLifecycle()
        val reviewing = trial!=null && !locked && state.owner==null && peer.state==CallState.IDLE &&
            intent.getStringExtra(ManagedCallNotifications.CALL)==trial?.id.toString()
        LaunchedEffect(state.owner,state.calls,entryGeneration,reviewing){
            if(!updateLockscreen(intent) && !reviewing) finish()
        }
        if (reviewing) { SimReviewPrompt(); return }
        // Do not compose another service's call cards during the frame before finish.
        if(!scopedEntryAllowed(intent,state))return
        val primary = ManagedCallPresentation.target(state.calls)
        if (primary != null && state.owner != null && primary.phase != ManagedCallPhase.SELECT_ACCOUNT) {
            key(state.owner, primary.id) {
                ManagedPhone(state, primary, locked, audioAllowed,
                    intent.getBooleanExtra(ManagedCallNotifications.SHOW_KEYPAD, false) &&
                        intent.getStringExtra(ManagedCallNotifications.CALL) == primary.id.toString(),
                    entryGeneration, minimize = { finish() })
            }
            return
        }
        var report by remember{mutableStateOf<SimAudioCapabilities?>(null)}
        var refresh by remember{mutableIntStateOf(0)}
        var readiness by remember{mutableStateOf<DialerReadiness?>(null)}
        var confirmRole by remember{mutableStateOf(false)}
        var roleError by remember{mutableStateOf(false)}
        val roleRequest=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){refresh++}
        val notificationRequest=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){refresh++}
        fun openSettings(target:Intent){
            roleError=false
            runCatching{roleRequest.launch(target)}.onFailure{roleError=true}
        }
        LaunchedEffect(refresh,resumeGeneration,setupVisible){
            if(!setupVisible){report=null;readiness=null;return@LaunchedEffect}
            val result=withContext(Dispatchers.IO){SimAudioProbe.read(applicationContext) to DialerReadiness.read(applicationContext)}
            report=result.first;readiness=result.second
        }
        LaunchedEffect(setupVisible){if(!setupVisible)confirmRole=false}
        if(confirmRole&&setupVisible)DpDialog(onDismissRequest={confirmRole=false},
            title={Text(stringResource(R.string.experimental_dialer_request))},
            text={Text(stringResource(R.string.experimental_dialer_notice))},
            confirmButton={TextButton(onClick={
                confirmRole=false;roleError=false
                val latest=ManagedCallUiBridge.state.value
                val request=if(ManagedCallPresentation.setupVisible(latest.calls,locked,latest.owner))
                    ExperimentalDialer.roleIntent(this@ManagedCallsActivity) else null
                if(request==null)roleError=true
                else runCatching{roleRequest.launch(request)}.onFailure{roleError=true}
            }){Text(stringResource(R.string.experimental_dialer_request))}},
            dismissButton={TextButton(onClick={confirmRole=false}){Text(stringResource(R.string.close))}})
        Scaffold(topBar = {
            if (setupVisible) PageTitle(stringResource(R.string.managed_calls_title)) { finish() }
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding),contentPadding=PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)){
                if (!setupVisible) item(key="header"){
                    Text(stringResource(R.string.managed_calls_title),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick={finish()}){Text(stringResource(R.string.close))}
                }
                if(setupVisible && readiness!=null)item(key="inactive"){
                    Text(stringResource(if(readiness?.roleHeld==true) R.string.managed_calls_ready else R.string.managed_calls_inactive))
                }else if(state.owner!=null && state.calls.isEmpty())item(key="empty"){
                    Text(stringResource(R.string.managed_calls_empty))
                }
                items(orderedCalls,key={"${state.owner}/${it.id}"}){call->
                    val token=state.owner
                    if(token!=null)ManagedCallCard(call,locked,
                        showKeypad = intent.getBooleanExtra(ManagedCallNotifications.SHOW_KEYPAD,false) &&
                            intent.getStringExtra(ManagedCallNotifications.CALL)==call.id.toString(),
                        generation = entryGeneration,
                        selectAccount={choice->ManagedCallUiBridge.selectAccount(token,call.id,choice)},
                        conference={target->ManagedCallUiBridge.conference(token,call.id,target)},peers=state.calls){action,digit->
                        ManagedCallUiBridge.dispatch(token,call.id,action,digit)
                    }
                }
                val owner=state.owner
                if(owner!=null && state.calls.isNotEmpty())item(key="audio"){
                    ManagedAudioControls(state.audio,audioAllowed,{id->ManagedCallUiBridge.changeRoute(owner,id)},
                        {muted->ManagedCallUiBridge.changeMute(owner,muted)})
                }
                if(setupVisible)item(key="role-readiness"){
                    Text(stringResource(R.string.dialer_readiness_title),style=MaterialTheme.typography.titleMedium)
                    readiness?.let{
                        CapabilityRow(R.string.dialer_role_available,it.roleAvailable)
                        CapabilityRow(R.string.dialer_role_held,it.roleHeld)
                        CapabilityRow(R.string.dialer_notifications,it.notifications)
                        CapabilityRow(R.string.dialer_fullscreen,it.fullscreen)
                        CapabilityRow(R.string.dialer_system_fallback,it.systemFallback)
                        if(ExperimentalDialer.enabled){
                            CapabilityRow(R.string.dialer_incoming_channel,it.incomingChannel)
                            CapabilityRow(R.string.dialer_ongoing_channel,it.ongoingChannel)
                        }
                    }
                    if(ExperimentalDialer.enabled){
                        Text(stringResource(R.string.experimental_dialer_notice))
                        val current=readiness
                        if(current!=null){
                            if(!current.notifications)TextButton(onClick={
                                if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(
                                        this@ManagedCallsActivity,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                                    notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }else openSettings(ExperimentalDialer.notificationSettings(this@ManagedCallsActivity))
                            }){Text(stringResource(R.string.dialer_enable_notifications))}
                            if(!current.notifications)TextButton(onClick={
                                openSettings(ExperimentalDialer.notificationSettings(this@ManagedCallsActivity))
                            }){Text(stringResource(R.string.dialer_notification_settings))}
                            if(current.incomingChannel!=true)TextButton(onClick={
                                openSettings(ExperimentalDialer.channelSettings(this@ManagedCallsActivity,ManagedCallNotifications.INCOMING))
                            }){Text(stringResource(R.string.dialer_incoming_channel))}
                            if(current.ongoingChannel!=true)TextButton(onClick={
                                openSettings(ExperimentalDialer.channelSettings(this@ManagedCallsActivity,ManagedCallNotifications.ONGOING))
                            }){Text(stringResource(R.string.dialer_ongoing_channel))}
                            if(Build.VERSION.SDK_INT>=34&&current.fullscreen!=true)TextButton(onClick={
                                ExperimentalDialer.fullscreenSettings(this@ManagedCallsActivity)?.let(::openSettings)
                            }){Text(stringResource(R.string.dialer_enable_fullscreen))}
                            if(current.roleHeld)TextButton(onClick={openSettings(ExperimentalDialer.settingsIntent())}){
                                Text(stringResource(R.string.experimental_dialer_settings))
                            }else{
                                OutlinedButton(enabled=current.canRequest&&(Build.VERSION.SDK_INT<34||current.fullscreen==true),
                                    onClick={confirmRole=true}){
                                    Text(stringResource(R.string.experimental_dialer_request))
                                }
                                if(!current.canRequest||(Build.VERSION.SDK_INT>=34&&current.fullscreen!=true))
                                    Text(stringResource(R.string.dialer_prerequisites_incomplete),style=MaterialTheme.typography.bodySmall)
                            }
                        }
                        if(roleError)Text(stringResource(R.string.experimental_dialer_error),color=MaterialTheme.colorScheme.error)
                    }else Text(stringResource(R.string.dialer_not_enabled))
                }
                if(setupVisible)item(key="capabilities"){
                    Text(stringResource(R.string.sim_audio_capabilities),style=MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.sim_audio_limitation))
                    report?.let{c->
                        CapabilityRow(R.string.sim_audio_telephony,c.telephony)
                        CapabilityRow(R.string.sim_audio_default_dialer,c.defaultDialer)
                        CapabilityRow(R.string.sim_audio_capture_permission,c.captureAudioOutputPermission)
                        SimSettingsReport()
                        Text(stringResource(R.string.sim_audio_effect_notice),style=MaterialTheme.typography.bodySmall)
                        CapabilityRow(R.string.sim_audio_aec,c.acousticEchoCanceler)
                        CapabilityRow(R.string.sim_audio_ns,c.noiseSuppressor)
                        CapabilityRow(R.string.sim_audio_agc,c.automaticGainControl)
                    }
                    TextButton(onClick={refresh++}){Text(stringResource(R.string.sim_audio_refresh))}
                }
            }
        }
    }
}

@Composable private fun CapabilityRow(label:Int,value:Boolean?){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(stringResource(label),modifier=Modifier.weight(1f))
        Text(stringResource(when(value){true->R.string.sim_audio_yes;false->R.string.sim_audio_no;null->R.string.sim_audio_unknown}))
    }
}

@Composable internal fun ManagedCallCard(call:ManagedCallSnapshot,locked:Boolean,showKeypad:Boolean,generation:Int,selectAccount:(UUID)->ManagedDispatch,conference:(UUID)->ManagedDispatch,peers:List<ManagedCallSnapshot>,dispatch:(ManagedCallAction,Char?)->ManagedDispatch){
    var result by remember(call.id,call.phase,call.accountSelectionPending,call.pendingCommand,call.commandUnconfirmed){mutableStateOf<ManagedDispatch?>(null)}
    var clock by remember(call.id){mutableLongStateOf(SystemClock.elapsedRealtime())}
    LaunchedEffect(call.id,call.timing,call.phase){
        clock=SystemClock.elapsedRealtime()
        if(call.timing.startedAtMs!=null&&call.timing.endedAtMs==null&&
            (call.phase==ManagedCallPhase.ACTIVE||call.phase==ManagedCallPhase.HOLDING)){
            while(true){delay(1000L);clock=SystemClock.elapsedRealtime()}
        }
    }
    var keypad by remember(call.id,generation){
        mutableStateOf(showKeypad && !locked && call.commandAllowed(ManagedCallAction.DTMF))
    }
    var mergeTarget by remember(call.id){mutableStateOf<UUID?>(null)}
    var conferenceCommand by remember(call.id){mutableStateOf<ManagedCallAction?>(null)}
    LaunchedEffect(locked,call){ 
        if(locked||conferenceCommand?.let{!call.commandAllowed(it)}==true)conferenceCommand=null
        if(locked||mergeTarget !in call.conferenceableIds)mergeTarget=null
        if(locked||!call.commandAllowed(ManagedCallAction.DTMF))keypad=false
    }
    mergeTarget?.takeUnless{locked}?.let{target->DpDialog(onDismissRequest={mergeTarget=null},
        title={Text(stringResource(R.string.managed_merge))},text={Text(stringResource(R.string.managed_merge_confirm))},
        confirmButton={TextButton(onClick={mergeTarget=null;result=conference(target)}){Text(stringResource(R.string.managed_merge))}},
        dismissButton={TextButton(onClick={mergeTarget=null}){Text(stringResource(R.string.close))}})}
    conferenceCommand?.takeUnless{locked||!call.commandAllowed(it)}?.let{action->
        DpDialog(onDismissRequest={conferenceCommand=null},
            title={Text(stringResource(R.string.managed_conference_action_confirm))},
            text={Text(stringResource(conferenceActionLabel(action)))},
            confirmButton={TextButton(onClick={conferenceCommand=null;result=dispatch(action,null)}){
                Text(stringResource(conferenceActionLabel(action)))
            }},
            dismissButton={TextButton(onClick={conferenceCommand=null}){Text(stringResource(R.string.close))}})
    }
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            val name=call.contactName?.takeUnless{locked||call.number==null}
            if(name!=null)Text(name,style=MaterialTheme.typography.titleLarge)
            Text(call.number?.takeUnless{locked}?:stringResource(R.string.managed_call_private),style=MaterialTheme.typography.titleMedium)
            if(call.direction!=ManagedCallDirection.UNKNOWN)Text(stringResource(
                if(call.direction==ManagedCallDirection.INCOMING)R.string.managed_direction_incoming
                else R.string.managed_direction_outgoing),style=MaterialTheme.typography.bodySmall)
            Text(stringResource(if(ManagedCallPresentation.waiting(call,peers))R.string.managed_waiting_call else when(call.phase){
                ManagedCallPhase.NEW->R.string.managed_phase_new
                ManagedCallPhase.SELECT_ACCOUNT->R.string.managed_phase_account
                ManagedCallPhase.CONNECTING->R.string.managed_phase_connecting
                ManagedCallPhase.DIALING->R.string.managed_phase_dialing
                ManagedCallPhase.RINGING->R.string.managed_phase_ringing
                ManagedCallPhase.ACTIVE->R.string.managed_phase_active
                ManagedCallPhase.HOLDING->R.string.managed_phase_holding
                ManagedCallPhase.DISCONNECTING->R.string.managed_phase_disconnecting
                ManagedCallPhase.DISCONNECTED->R.string.managed_phase_disconnected
                ManagedCallPhase.UNKNOWN->R.string.managed_phase_unavailable
            }))
            if(call.phase in setOf(ManagedCallPhase.ACTIVE,ManagedCallPhase.HOLDING,ManagedCallPhase.DISCONNECTING,ManagedCallPhase.DISCONNECTED)){
                call.timing.elapsedSeconds(clock)?.let{seconds->
                    Text(stringResource(R.string.managed_observed_duration,ManagedCallTiming.format(seconds)),
                        style=MaterialTheme.typography.bodyMedium)
                }
            }
            if(call.phase==ManagedCallPhase.DISCONNECTED)call.endReason?.let{reason->
                Text(stringResource(when(reason){
                    ManagedCallEndReason.LOCAL->R.string.managed_end_local
                    ManagedCallEndReason.REMOTE->R.string.managed_end_remote
                    ManagedCallEndReason.MISSED->R.string.managed_end_missed
                    ManagedCallEndReason.REJECTED->R.string.managed_end_rejected
                    ManagedCallEndReason.BUSY->R.string.managed_end_busy
                    ManagedCallEndReason.ERROR->R.string.managed_end_error
                    ManagedCallEndReason.CANCELED->R.string.managed_end_canceled
                    ManagedCallEndReason.UNKNOWN->R.string.managed_end_unknown
                }),style=MaterialTheme.typography.bodySmall)
            }
            if(ManagedCallPresentation.waiting(call,peers))
                Text(stringResource(R.string.managed_waiting_notice),style=MaterialTheme.typography.bodySmall)
            if(call.conference)Text(stringResource(R.string.managed_conference))
            if(call.hasParent)Text(stringResource(R.string.managed_conference_participant))
            if(call.participantCount>0)Text(stringResource(R.string.managed_conference_count,call.participantCount))
            if(call.phase==ManagedCallPhase.SELECT_ACCOUNT){
                if(call.accountSelectionPending||call.pendingCommand!=null)Text(stringResource(R.string.managed_account_pending))
                else if(call.accounts.isEmpty())Text(stringResource(R.string.managed_account_unavailable))
                else for((index,choice) in call.accounts.withIndex()){
                    val label=choice.label?.takeUnless{locked}
                    val title=if(label==null)stringResource(R.string.managed_account_index,index+1)
                        else stringResource(R.string.managed_account_label,index+1,label)
                    OutlinedButton(enabled=!locked,onClick={result=selectAccount(choice.token)},modifier=Modifier.fillMaxWidth()){
                        Text(title)
                    }
                }
            }
            for((action,label) in listOf(
                ManagedCallAction.ANSWER to R.string.managed_answer,
                ManagedCallAction.REJECT to R.string.managed_reject,
                ManagedCallAction.HANG_UP to R.string.managed_hangup,
                ManagedCallAction.HOLD to R.string.managed_hold,
                ManagedCallAction.RESUME to R.string.managed_resume
            )){
                if(call.permits(action)){
                    val permitted=call.commandAllowed(action)&&(action!=ManagedCallAction.RESUME||ManagedCallPresentation.resumeAllowed(call,peers))
                    OutlinedButton(enabled=permitted,onClick={result=dispatch(action,null)},modifier=Modifier.fillMaxWidth()){
                        Text(stringResource(label))
                    }
                    if(action==ManagedCallAction.RESUME&&call.pendingCommand==null&&!permitted)Text(stringResource(R.string.managed_resume_hold_first),style=MaterialTheme.typography.bodySmall)
                }
            }
            if(!locked)for(action in listOf(ManagedCallAction.MERGE_CONFERENCE,
                ManagedCallAction.SWAP_CONFERENCE,ManagedCallAction.SEPARATE_CONFERENCE)){
                if(call.commandAllowed(action))OutlinedButton(onClick={conferenceCommand=action},modifier=Modifier.fillMaxWidth()){
                    Text(stringResource(conferenceActionLabel(action)))
                }
            }
            if(!locked)for(target in peers.filter{it.id in call.conferenceableIds}){
                OutlinedButton(onClick={mergeTarget=target.id},modifier=Modifier.fillMaxWidth()){
                    Text(stringResource(R.string.managed_merge_with,target.number?:stringResource(R.string.managed_call_private)))
                }
            }
            if(!locked&&call.commandAllowed(ManagedCallAction.DTMF)){
                TextButton(onClick={keypad=!keypad}){Text(stringResource(R.string.managed_dtmf))}
                if(keypad)for(row in listOf("123","456","789","*0#"))Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    for(digit in row)OutlinedButton(onClick={result=dispatch(ManagedCallAction.DTMF,digit)},
                        modifier=Modifier.weight(1f)){Text(digit.toString())}
                }
            }
            if(call.pendingCommand!=null){
                Text(stringResource(R.string.managed_lifecycle_pending),style=MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }else if(call.commandUnconfirmed){
                Text(stringResource(R.string.managed_lifecycle_unconfirmed),color=MaterialTheme.colorScheme.error)
            }
            result?.takeUnless{it==ManagedDispatch.SENT&&call.pendingCommand!=null}?.let{r->
                Text(stringResource(if(r==ManagedDispatch.SENT)R.string.managed_command_sent else R.string.managed_command_failed),
                    style=MaterialTheme.typography.bodySmall,
                    color=if(r==ManagedDispatch.SENT)MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun conferenceActionLabel(action:ManagedCallAction):Int=when(action){
    ManagedCallAction.MERGE_CONFERENCE->R.string.managed_conference_merge
    ManagedCallAction.SWAP_CONFERENCE->R.string.managed_conference_swap
    ManagedCallAction.SEPARATE_CONFERENCE->R.string.managed_conference_separate
    else->error("Not a conference command")
}

@Composable internal fun ManagedAudioControls(audio:ManagedAudioSnapshot,enabled:Boolean,route:(String)->ManagedDispatch,mute:(Boolean)->ManagedDispatch){
    var failed by remember(audio.currentId,audio.pendingRouteId,audio.muted,audio.pendingMute,enabled){mutableStateOf(false)}
    Text(stringResource(R.string.managed_audio_routes),style=MaterialTheme.typography.titleMedium)
    if(!enabled)Text(stringResource(R.string.managed_audio_unavailable_now),style=MaterialTheme.typography.bodySmall)
    audio.muted?.let{value->
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Text(stringResource(R.string.managed_audio_mute),modifier=Modifier.weight(1f))
            Switch(checked=value,enabled=enabled&&audio.permitsMute(!value),onCheckedChange={failed=mute(it)!=ManagedDispatch.SENT})
        }
    }
    if(audio.pendingMute!=null){
        Text(stringResource(R.string.managed_mute_pending),style=MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if(audio.pendingRouteId!=null){
        Text(stringResource(R.string.managed_route_pending),style=MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if(audio.available.isEmpty())Text(stringResource(R.string.managed_route_none),style=MaterialTheme.typography.bodySmall)
    val kindCounts=remember(audio.available){audio.available.groupingBy{it.kind}.eachCount()}
    val kindIndices=mutableMapOf<ManagedAudioKind,Int>()
    for(endpoint in audio.available){
        val label=stringResource(when(endpoint.kind){
            ManagedAudioKind.EARPIECE->R.string.managed_audio_earpiece
            ManagedAudioKind.SPEAKER->R.string.managed_audio_speaker
            ManagedAudioKind.WIRED->R.string.managed_audio_wired
            ManagedAudioKind.BLUETOOTH->R.string.managed_audio_bluetooth
            ManagedAudioKind.STREAMING->R.string.managed_audio_streaming
            ManagedAudioKind.UNKNOWN->R.string.sim_audio_unknown
        })
        val index=(kindIndices[endpoint.kind]?:0)+1
        kindIndices[endpoint.kind]=index
        val title=if((kindCounts[endpoint.kind]?:0)>1)"$label ($index)" else label
        FilterChip(selected=audio.currentId==endpoint.id,enabled=enabled&&audio.permitsRoute(endpoint.id),
            onClick={failed=route(endpoint.id)!=ManagedDispatch.SENT},label={Text(title)})
    }
    if(audio.routeFailed)Text(stringResource(R.string.managed_route_failed),color=MaterialTheme.colorScheme.error)
    if(audio.muteFailed)Text(stringResource(R.string.managed_mute_failed),color=MaterialTheme.colorScheme.error)
    else if(failed&&!audio.routeFailed)Text(stringResource(R.string.managed_command_failed),color=MaterialTheme.colorScheme.error)
}
