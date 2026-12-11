// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.AsrReminderSchedule
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Generic daily reminder. Never reads the archive or queue, no wakeup or exact alarm. */
internal class AsrScheduleReminder(context:Context){
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("asr_reminder_schedule",Context.MODE_PRIVATE)
    private val alarms=app.getSystemService(AlarmManager::class.java)
    private val notifications=app.getSystemService(NotificationManager::class.java)
    fun enabled()=prefs.getBoolean("enabled",false)
    fun permitted():Boolean{
        if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(app,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false
        val manager=notifications?:return false
        return manager.areNotificationsEnabled()&&manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    private fun alarmIntent()=PendingIntent.getBroadcast(app,REQUEST,Intent(app,AsrScheduleReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun dismissNotification(){notifications?.cancel(NOTIFICATION)}
    fun configure(enable:Boolean,hour:Int)=synchronized(LOCK){
        require(hour in 0..23)
        if(enable)check(permitted())
        check(prefs.edit().putBoolean("enabled",enable).putInt("hour",hour).remove("next").remove("zone").commit())
        alarms?.cancel(alarmIntent())
        dismissNotification()
        if(enable)schedule(Instant.now(),ZoneId.systemDefault(),hour,lastDate())
    }
    private fun lastDate()=prefs.getString("last_date",null)?.let{runCatching{LocalDate.parse(it)}.getOrNull()}
    private fun schedule(now:Instant,zone:ZoneId,hour:Int,last:LocalDate?){
        val next=AsrReminderSchedule.next(now,zone,hour,last)
        check(prefs.edit().putLong("next",next.toEpochMilli()).putString("zone",zone.id).commit())
        requireNotNull(alarms).set(AlarmManager.RTC,next.toEpochMilli(),alarmIntent())
    }
    fun restore(deliver:Boolean)=synchronized(LOCK){
        if(!enabled()||!permitted()){
            alarms?.cancel(alarmIntent())
            dismissNotification()
            return@synchronized
        }
        val hour=prefs.getInt("hour",-1)
        if(hour !in 0..23){configure(false,2);return@synchronized}
        val now=Instant.now()
        val zone=ZoneId.systemDefault()
        var last=lastDate()
        val epoch=prefs.getLong("next",0L)
        val planned=if(epoch>0&&prefs.getString("zone",null)==zone.id)Instant.ofEpochMilli(epoch) else null
        val due=deliver&&planned!=null&&AsrReminderSchedule.due(now,planned,zone,hour,last)
        if(due){
            last=now.atZone(zone).toLocalDate()
            check(prefs.edit().putString("last_date",last.toString()).commit())
        }
        alarms?.cancel(alarmIntent())
        schedule(now,zone,hour,last)
        if(due)notifyGeneric()
    }
    private fun notifyGeneric(){
        if(!permitted())return
        val manager=notifications?:return
        manager.createNotificationChannel(NotificationChannel(CHANNEL,app.getString(R.string.archive_asr_schedule_channel),NotificationManager.IMPORTANCE_LOW).apply{
            lockscreenVisibility=Notification.VISIBILITY_SECRET
        })
        if(!permitted())return
        val open=PendingIntent.getActivity(app,REQUEST,Intent(app,ArchiveActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE)
        manager.notify(NOTIFICATION,Notification.Builder(app,CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(app.getString(R.string.archive_asr_schedule_title))
            .setContentText(app.getString(R.string.archive_asr_schedule_body))
            .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET)
            .setCategory(Notification.CATEGORY_REMINDER).build())
    }
    companion object{
        internal const val ACTION="com.dpsmpx.dpcall.ASR_SCHEDULE_REMINDER"
        private const val REQUEST=7420
        private const val NOTIFICATION=7422
        private const val CHANNEL="asr_schedule_reminders"
        private val LOCK=Any()
    }
}
class AsrScheduleReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val action=intent.action
        if(action !in setOf(AsrScheduleReminder.ACTION,Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED))return
        val pending=goAsync()
        val app=context.applicationContext
        executor.execute{
            try{AsrScheduleReminder(app).restore(action==AsrScheduleReminder.ACTION)}
            catch(_:Exception){/* Fail closed: no archive access or retry loop. */}
            finally{pending.finish()}
        }
    }
    private companion object{val executor=java.util.concurrent.Executors.newSingleThreadExecutor()}
}
