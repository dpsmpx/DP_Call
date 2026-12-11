// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock

/** Process-only handoff. No archive capability or recording identifier in an intent. */
internal object BackgroundAsrCoordinator{
    data class Task(val token:String,val access:AsrQueueAccess,val gate:AsrConditionGate)
    private var current:Task?=null
    private var claimed=false
    private val running=MutableStateFlow(false)
    val active=running.asStateFlow()
    @Synchronized fun launch(context:Context,access:AsrQueueAccess,gate:AsrConditionGate):Boolean{
        if(current!=null||!access.isAuthorized())return false
        val task=Task(UUID.randomUUID().toString(),access,gate)
        current=task;claimed=false;running.value=true
        try{
            ContextCompat.startForegroundService(context,Intent(context,BackgroundAsrService::class.java)
                .setAction(BackgroundAsrService.START).putExtra(BackgroundAsrService.TOKEN,task.token))
            Handler(Looper.getMainLooper()).postDelayed({
                synchronized(this){if(current===task&&!claimed){task.access.close();release(task)}}
            },10_000)
            return true
        }catch(_:Exception){task.access.close();release(task);return false}
    }
    @Synchronized fun claim(token:String?):Task?{
        val task=current?:return null
        if(claimed||task.token!=token||!task.access.isAuthorized())return null
        claimed=true
        return task
    }
    @Synchronized fun revoke(token:String?=null){
        val task=current?:return
        if(token!=null&&token!=task.token)return
        task.gate.revoke()
        task.access.close()
        if(!claimed)release(task)
    }
    @Synchronized fun release(task:Task){
        task.gate.revoke()
        task.access.close()
        if(current===task){current=null;claimed=false;running.value=false}
    }
}

class BackgroundAsrService:Service(){
    private var task:BackgroundAsrCoordinator.Task?=null
    private var worker:Job?=null
    private var monitor:Job?=null
    private var callWatch:Job?=null
    private var simWatch:Job?=null
    private var lastBucket=-1
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val conditionChanges=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            val current=task?:return
            if(intent?.action==Intent.ACTION_SCREEN_OFF||!current.gate.allowed(force=true))
                BackgroundAsrCoordinator.revoke(current.token)
        }
    }
    override fun onCreate(){
        super.onCreate()
        ContextCompat.registerReceiver(this,conditionChanges,IntentFilter().apply{
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        },ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val token=intent?.getStringExtra(TOKEN)
        if(intent?.action==STOP){
            if(token!=null&&task?.token==token)BackgroundAsrCoordinator.revoke(token)
            if(task==null&&!BackgroundAsrCoordinator.active.value)stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if(task!=null)return START_NOT_STICKY
        val accepted=if(intent?.action==START)BackgroundAsrCoordinator.claim(token)else null
        if(accepted==null){if(!BackgroundAsrCoordinator.active.value)stopSelfResult(startId);return START_NOT_STICKY}
        task=accepted
        try{
            check(accepted.gate.allowed(force=true))
            startForeground(ID,notification(accepted.token))
        }catch(_:Exception){
            BackgroundAsrCoordinator.release(accepted);task=null;stopSelf();return START_NOT_STICKY
        }
        lastBucket=-1
        monitor=scope.launch{
            while(isActive){
                delay(1000)
                if(!accepted.gate.allowed(force=true)||!accepted.access.isAuthorized()){
                    BackgroundAsrCoordinator.revoke(accepted.token)
                    break
                }
            }
        }
        callWatch=scope.launch{CallManager.uiState.collect{if(it.state.isActive)BackgroundAsrCoordinator.revoke(accepted.token)}}
        simWatch=scope.launch{ManagedCallUiBridge.state.collect{if(it.owner!=null)BackgroundAsrCoordinator.revoke(accepted.token)}}
        worker=scope.launch(start=CoroutineStart.UNDISPATCHED){
            try{
                withContext(Dispatchers.IO){
                    ArchiveActivity.WRITER.withLock{
                        val cancelled={ !accepted.access.isAuthorized() }
                        ResumableAsrRunner.runAuthorized(accepted.access,VoskModelRepository.SMALL_RU.sha256,
                            {action->VoskModelRepository(applicationContext).withEngine(cancelled){engine->action(engine)}},cancelled,
                            progress={queue->
                                val bucket=AsrProgressBucket.of(queue.completed,queue.ids.size)
                                Handler(Looper.getMainLooper()).post{publishProgress(accepted,bucket)}
                            })
                    }
                }
            }catch(_:Exception){ /* Encrypted checkpoint remains for explicit resume. */ }
            catch(_:LinkageError){ /* Native model unavailable. */ }
            finally{
                monitor?.cancel();callWatch?.cancel();simWatch?.cancel()
                if(task===accepted){
                    task=null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                BackgroundAsrCoordinator.release(accepted)
            }
        }
        return START_NOT_STICKY
    }
    private fun publishProgress(expected:BackgroundAsrCoordinator.Task,bucket:Int){
        if(task!==expected||!expected.access.isAuthorized()||bucket<=lastBucket)return
        lastBucket=bucket
        try{
            requireNotNull(getSystemService(NotificationManager::class.java)).notify(ID,notification(expected.token,bucket))
        }catch(_:Exception){BackgroundAsrCoordinator.revoke(expected.token)}
    }
    private fun notification(token:String,bucket:Int?=null):Notification{
        val manager=requireNotNull(getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(NotificationChannel(CHANNEL,getString(R.string.archive_asr_background_channel),NotificationManager.IMPORTANCE_LOW).apply{
            lockscreenVisibility=Notification.VISIBILITY_SECRET
        })
        check(permitted(this))
        val stop=PendingIntent.getService(this,ID,Intent(this,BackgroundAsrService::class.java)
            .setAction(STOP).setData(android.net.Uri.parse("dpcall-asr-stop:"+token)).putExtra(TOKEN,token),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(getString(R.string.archive_asr_background_title))
            .setContentText(getString(R.string.archive_asr_background_body))
            .setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(if(bucket==null)0 else 100,bucket?:0,bucket==null)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,android.R.drawable.ic_menu_close_clear_cancel),
                getString(R.string.archive_cancel_asr),stop).build()).build()
    }
    override fun onTimeout(startId:Int,fgsType:Int){
        task?.let{BackgroundAsrCoordinator.revoke(it.token)}
        stopSelf()
    }
    override fun onDestroy(){
        task?.let{BackgroundAsrCoordinator.revoke(it.token)}
        worker?.cancel()
        unregisterReceiver(conditionChanges)
        scope.cancel()
        super.onDestroy()
    }
    companion object{
        internal const val START="com.dpsmpx.dpcall.ASR_BACKGROUND_START"
        internal const val STOP="com.dpsmpx.dpcall.ASR_BACKGROUND_STOP"
        internal const val TOKEN="asr_run_token"
        private const val CHANNEL="asr_background"
        private const val ID=7423
        internal fun permitted(context:Context):Boolean{
            if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false
            val manager=context.getSystemService(NotificationManager::class.java)?:return false
            return manager.areNotificationsEnabled()&&manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
        }
        internal fun gate(context:Context,policy:AutoAsrPolicy):AsrConditionGate{
            val app=context.applicationContext
            return AsrConditionGate(SystemClock::elapsedRealtime){conditions(app,policy)}
        }
        private fun conditions(context:Context,policy:AutoAsrPolicy):Boolean=runCatching{
            val power=context.getSystemService(PowerManager::class.java)?:return false
            val keyguard=context.getSystemService(KeyguardManager::class.java)?:return false
            if(!power.isInteractive||keyguard.isDeviceLocked||!permitted(context))return false
            if(CallManager.uiState.value.state.isActive||ManagedCallUiBridge.occupiesCallSession())return false
            val battery=context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1
            val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,-1)?:-1
            val percent=if(level>=0&&scale>0&&level<=scale)(level.toLong()*100/scale).toInt()else null
            val charging=context.getSystemService(BatteryManager::class.java)?.isCharging
            val hot=if(Build.VERSION.SDK_INT>=29)power.currentThermalStatus>=PowerManager.THERMAL_STATUS_SEVERE else false
            policy.powerBlock(AutoAsrPolicy.Power(charging,percent,power.isPowerSaveMode,hot))==null
        }.getOrDefault(false)
    }
}
