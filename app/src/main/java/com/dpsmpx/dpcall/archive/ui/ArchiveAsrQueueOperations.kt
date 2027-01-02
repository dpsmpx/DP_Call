// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Activity
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.tasks.*
import java.time.LocalDate
import java.util.UUID
import com.dpsmpx.dpcall.archive.platform.ArchiveMediaSource
import com.dpsmpx.dpcall.archive.platform.ArchiveKeyVault
import com.dpsmpx.dpcall.archive.platform.ArchiveBackupFiles
import com.dpsmpx.dpcall.archive.platform.ArchiveSettings
import com.dpsmpx.dpcall.archive.platform.AsrScheduleReminder
import com.dpsmpx.dpcall.archive.platform.BackgroundAsrService
import com.dpsmpx.dpcall.archive.platform.BackgroundAsrCoordinator
import com.dpsmpx.dpcall.archive.platform.ArchiveStorageNotifications
import com.dpsmpx.dpcall.archive.platform.XiaomiCallSource
import com.dpsmpx.dpcall.archive.platform.VoskModelRepository
import com.dpsmpx.dpcall.archive.platform.PrivateReminderScheduler
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.data.CallLogRepository
import com.dpsmpx.dpcall.data.toPeerHistory
import com.dpsmpx.dpcall.telephony.ExperimentalDialer
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.telephony.SystemCallLogSource
import com.dpsmpx.dpcall.telephony.SystemCallLogScan
import com.dpsmpx.dpcall.telephony.PhoneContactsRepository
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private fun ArchiveActivity.autoPower():AutoAsrPolicy.Power{
    val battery=runCatching{registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))}.getOrNull()
    val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1
    val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,-1)?:-1
    val percent=if(level>=0&&scale>0&&level<=scale)(level.toLong()*100/scale).toInt() else null
    val charging=runCatching{getSystemService(BatteryManager::class.java)?.isCharging}.getOrNull()
    val manager=getSystemService(PowerManager::class.java)
    val saver=runCatching{manager?.isPowerSaveMode}.getOrNull()
    val hot=if(Build.VERSION.SDK_INT>=29)runCatching{
        manager?.currentThermalStatus?.let{it>=PowerManager.THERMAL_STATUS_SEVERE}
    }.getOrNull() else false
    return AutoAsrPolicy.Power(charging,percent,saver,hot)
}
internal fun ArchiveActivity.checkAutoAsr(){
    if(!resumed||!unlocked||archive?.isAuthorized()!=true)return
    if(autoRunning){
        val block=autoAsr.powerBlock(autoPower())
        if(block!=null){
            autoPowerBlock=block
            autoPaused=true
            operation?.cancel()
        }
    }else maybeAutoAsr()
}
internal fun ArchiveActivity.applyAsrRecovery(result:AsrRecoveryState){
    when(result){
        is AsrRecoveryState.Ready->{
            pendingQueue=result.queue
            autoQueueWarning=result.deferred
            asrQueueUnavailable=false
        }
        AsrRecoveryState.Unavailable->{
            pendingQueue=null
            asrQueueUnavailable=true
            autoPowerBlock=null
        }
    }
}
internal fun ArchiveActivity.retryAsrRecovery(){
    val active=archive?:return
    if(busy||catalogFailures>0||!active.isAuthorized()||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
    val stamp=generation
    val policy=autoAsr
    busy=true
    operation=lifecycleScope.launch{
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.inspectImportAsr(policy,VoskModelRepository.SMALL_RU.sha256)
            }}
            if(stamp==generation&&active.isAuthorized())applyAsrRecovery(result)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
internal fun ArchiveActivity.diagnoseAsr(fullAudio:Boolean){
    val active=archive?:return
    if(busy||!active.isAuthorized()||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
    val stamp=generation
    showAsrDiagnostic=true;asrDiagnostic=null;diagnosticProgress=0;busy=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.diagnoseAsr(fullAudio,{!job.isActive||!callsPermitArchive()}){done,total->
                    runOnUiThread{if(stamp==generation&&active.isAuthorized())diagnosticProgress=if(total==0)100 else (done.toLong()*100/total).toInt()}
                }
            }}
            if(stamp==generation&&active.isAuthorized()){asrDiagnostic=report;diagnosticProgress=100}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
internal fun ArchiveActivity.quarantineAsrQueue(){
    val active=archive?:return
    if(busy||catalogFailures>0||!asrQueueUnavailable||!active.isAuthorized()||!callsPermitArchive()||
        asrDiagnostic?.queueState!=ArchiveAsrDiagnostic.QueueState.UNAVAILABLE)return
    val stamp=generation
    val policy=autoAsr
    busy=true;autoAttempted=true
    operation=lifecycleScope.launch{
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val moved=active.quarantineUnavailableQueue()
                moved to active.inspectImportAsr(policy,VoskModelRepository.SMALL_RU.sha256)
            }}
            if(stamp==generation&&active.isAuthorized()){
                applyAsrRecovery(result.second)
                asrDiagnostic=null
                status=if(result.first)R.string.archive_asr_quarantined else R.string.archive_asr_queue_retry
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
internal fun ArchiveActivity.maybeAutoAsr(){
    if(asrQueueUnavailable||catalogFailures>0)return
    val q=pendingQueue?:return
    if(autoAttempted||autoAsr.mode==AutoAsrPolicy.Mode.MANUAL||!q.automatic||
        q.modelHash!=VoskModelRepository.SMALL_RU.sha256||q.remaining==0||
        !resumed||!started||!unlocked||archive?.isAuthorized()!=true)return
    val power=autoPower()
    autoPowerBlock=autoAsr.powerBlock(power)
    if(autoPowerBlock!=null||!AutoAsrPolicy.canStart(autoAsr,q,true,
        busy||backupSelection!=null||textExportSelection!=null||backupReport!=null||generationInventory!=null||generationTarget!=null||playingRecord!=null||showAutoSettings||showAsrDiagnostic||confirmQuarantine||showPendingRecordings||showSystemHistory||storageDialog||
            confirmSkip!=null||confirmClear||confirmBatch!=null||confirmAutoImport||confirmBackgroundAsr!=null||confirmDiarization||privateEditor!=null||
            questionOpen||archiveQuestionOpen||relatedOpen||conversationNotes!=null||speakerEdit!=null||textEdit!=null||transcriptReview!=null||soundComparison!=null||removeTaskId!=null||confirmReminders||taskProposal!=null||preview!=null,
        callsPermitArchive(),java.time.LocalTime.now().hour,power.charging==true))return
    runBatch(automatic=true)
}
internal fun ArchiveActivity.updateAutoAsr(value:AutoAsrPolicy){
    if(busy)return
    autoAsr=value
    settings.autoAsr=value
    if(asrReminderEnabled){
        runCatching{asrReminder.configure(value.mode==AutoAsrPolicy.Mode.SCHEDULED,value.hour)}
            .onFailure{status=R.string.archive_io_error}
        asrReminderEnabled=asrReminder.enabled()
    }
}
internal fun ArchiveActivity.toggleAsrReminder(enable:Boolean){
    if(busy||archive?.isAuthorized()!=true)return
    if(enable&&autoAsr.mode!=AutoAsrPolicy.Mode.SCHEDULED)return
    if(enable&&!asrReminder.permitted()){
        if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)
            !=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),7421)
        status=R.string.archive_reminder_permission
        return
    }
    runCatching{asrReminder.configure(enable,autoAsr.hour)}.onFailure{status=R.string.archive_io_error}
    asrReminderEnabled=asrReminder.enabled()
}
internal fun ArchiveActivity.startBackgroundAsr(expected:PendingAsrQueue){
    val active=archive?:return
    if(busy||catalogFailures>0||asrQueueUnavailable||!resumed||!active.isAuthorized()||!callsPermitArchive()||
        pendingQueue!=expected||BackgroundAsrCoordinator.active.value)return
    if(!BackgroundAsrService.permitted(this)){
        if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)
            !=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),7424)
        status=R.string.archive_reminder_permission
        return
    }
    val stamp=generation
    val policy=autoAsr
    val gate=BackgroundAsrService.gate(applicationContext,policy)
    busy=true
    closePlayer()
    operation=lifecycleScope.launch{
        var grant:AsrQueueAccess?=null
        try{
            withContext(Dispatchers.IO){
                ArchiveActivity.WRITER.withLock{
                    grant=active.authorizeBackgroundAsrQueue(expected,SystemClock::elapsedRealtime,AsrQueueAccess.MAX_DURATION_MS){
                        gate.allowed()
                    }
                }
            }
            if(stamp!=generation||!resumed||!active.isAuthorized()||!callsPermitArchive())return@launch
            val access=requireNotNull(grant)
            if(BackgroundAsrCoordinator.launch(this@startBackgroundAsr,access,gate)){
                grant=null // ownership transferred; foreground UI is revoked.
                lock()
            }else status=R.string.archive_asr_error
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_asr_error}
        finally{grant?.let{it.close();gate.revoke()};if(stamp==generation)busy=false}
    }
}
internal fun ArchiveActivity.runBatch(ids: List<java.util.UUID>? = null,automatic:Boolean=false) {
    val active = archive ?: return
    if (busy || catalogFailures>0 || asrQueueUnavailable || !active.isAuthorized() || !callsPermitArchive() || BackgroundAsrCoordinator.active.value) return
    autoAttempted=true
    autoRunning=automatic
    autoPaused=false
    if(!automatic)autoPowerBlock=null
    finishedQueue=null
    closePlayer()
    val stamp = generation
    busy = true
    transcribing = true
    asrSegments = 0
    status = null
    operation = lifecycleScope.launch {
        val worker = currentCoroutineContext().job
        try {
            withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val repo = VoskModelRepository(this@runBatch)
                    val cancelled = { !worker.isActive || !active.isAuthorized() || !callsPermitArchive() }
                    if (ids != null) {
                        check(active.pendingAsrQueue() == null)
                        active.saveAsrQueue(PendingAsrQueue(VoskModelRepository.SMALL_RU.sha256,ids.distinct()))
                    }
                    val queue = active.pendingAsrQueue() ?: return@withLock
                    if(automatic&&!queue.automatic)return@withLock
                    runOnUiThread { if (stamp == generation) pendingQueue = queue }
                    var segments = 0
                    ResumableAsrRunner(active).runLazy(VoskModelRepository.SMALL_RU.sha256,
                        withEngine={action->repo.withEngine(cancelled){engine->action(engine)}},cancelled=cancelled,
                        progress={update->runOnUiThread{if(stamp==generation&&active.isAuthorized()){
                            pendingQueue=update
                            if(update.remaining==0)finishedQueue=update
                        }}},
                        onSegment={_,_->
                            val count=++segments
                            runOnUiThread{if(stamp==generation&&transcribing)asrSegments=count}
                        })
                }
            }
        } catch (e: CancellationException) {
            if (stamp == generation) status = if(autoPaused)R.string.archive_auto_asr_paused else R.string.archive_asr_cancelled
            throw e
        } catch (_: Exception) { if (stamp == generation) status = R.string.archive_asr_error }
        catch (_: LinkageError) { if (stamp == generation) status = R.string.archive_asr_error }
        finally {
            if (stamp == generation) {
                withContext(NonCancellable) {
                    try {
                        val q = withContext(Dispatchers.IO) { ArchiveActivity.WRITER.withLock { active.pendingAsrQueue() } }
                        if (stamp == generation) pendingQueue = q
                    } catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
                }
                if (stamp == generation) { busy = false; transcribing = false; autoRunning=false }
            }
        }
    }
}

internal fun ArchiveActivity.changeQueue(skip: Boolean,expected:PendingAsrQueue?=null) {
    val active = archive ?: return
    if (busy || catalogFailures>0 || asrQueueUnavailable || !active.isAuthorized()) return
    val stamp = generation
    busy = true
    operation = lifecycleScope.launch {
        try {
            val q = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val current = active.pendingAsrQueue()
                    if(skip){
                        if(current==null||current!=expected||current.remaining==0)return@withLock current to null
                        val next=current.advanceSkipped()
                        active.saveAsrQueue(next)
                        if(next.remaining==0){
                            active.clearAsrQueue()
                            return@withLock null to next
                        }
                        next to null
                    }else{
                        active.clearAsrQueue()
                        null to null
                    }
                }
            }
            if (stamp == generation && active.isAuthorized()) {pendingQueue=q.first;finishedQueue=q.second}
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
        finally { if (stamp == generation) busy = false }
    }
}
