// SPDX-License-Identifier: GPL-3.0-only
// AlarmManager + immutable PendingIntent pattern adapted from DP Clock Scheduler.kt.
package com.dpsmpx.dpcall.archive.platform

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.tasks.PrivateReminderPlan
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity
import java.time.ZoneId

/** Inexact single alarm; no archive key or task content available to receiver. */
internal class PrivateReminderScheduler(context:Context) {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("private_reminder_projection",Context.MODE_PRIVATE)
    private val alarms=app.getSystemService(AlarmManager::class.java)
    private val notifications=app.getSystemService(NotificationManager::class.java)
    fun enabled()=prefs.getBoolean("enabled",false)
    fun permitted()=(Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(app,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        notifications.areNotificationsEnabled() && notifications.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
    private fun alarmIntent()=PendingIntent.getBroadcast(app,7410,
        Intent(app,PrivateReminderReceiver::class.java).setAction(ACTION),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun save(plan:PrivateReminderPlan?) {
        check(prefs.edit().putString("plan",plan?.encode()).commit())
    }
    private fun cancelAlarm() { alarms.cancel(alarmIntent()) }
    fun invalidate()=synchronized(LOCK) {
        save(null)
        cancelAlarm()
        notifications.cancel(NOTIFICATION)
    }
    fun setEnabled(value:Boolean)=synchronized(LOCK) {
        if(value) check(permitted())
        check(prefs.edit().putBoolean("enabled",value).remove("plan").commit())
        cancelAlarm()
        notifications.cancel(NOTIFICATION)
    }
    fun replace(plan:PrivateReminderPlan)=synchronized(LOCK) {
        if(!enabled()) return@synchronized
        if(!permitted() || plan.zone!=ZoneId.systemDefault().id) { invalidate();return@synchronized }
        save(plan)
        schedule(plan)
    }
    private fun schedule(plan:PrivateReminderPlan) {
        cancelAlarm()
        plan.instants.firstOrNull()?.let{alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(it,System.currentTimeMillis()+1000),alarmIntent())}
    }
    fun restoreOrDeliver(now:Long=System.currentTimeMillis())=synchronized(LOCK) {
        if(!enabled() || !permitted()) { invalidate();return@synchronized }
        val raw=prefs.getString("plan",null) ?: return@synchronized
        val plan=runCatching{PrivateReminderPlan.decode(raw)}.getOrElse{invalidate();return@synchronized}
        if(plan.zone!=ZoneId.systemDefault().id) { invalidate();return@synchronized }
        val (due,remaining)=plan.partition(now)
        save(remaining)
        schedule(remaining)
        if(due) notifyGeneric()
    }
    private fun notifyGeneric() {
        if(!permitted()) return
        notifications.createNotificationChannel(NotificationChannel(CHANNEL,app.getString(R.string.archive_reminder_channel),NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(app,7411,Intent(app,ArchiveActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(NOTIFICATION,Notification.Builder(app,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(app.getString(R.string.archive_reminder_title))
            .setContentText(app.getString(R.string.archive_reminder_body))
            .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET)
            .setCategory(Notification.CATEGORY_REMINDER).build())
    }
    companion object {
        internal const val ACTION="com.dpsmpx.dpcall.PRIVATE_TASK_REMINDER"
        private const val CHANNEL="private_task_reminders"
        private const val NOTIFICATION=7412
        private val LOCK=Any()
    }
}
class PrivateReminderReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action !in setOf(PrivateReminderScheduler.ACTION,Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED)) return
        val pending=goAsync()
        val app=context.applicationContext
        executor.execute {
            try { PrivateReminderScheduler(app).restoreOrDeliver() }
            catch (_:Exception) { runCatching{PrivateReminderScheduler(app).invalidate()} }
            finally { pending.finish() }
        }
    }
    private companion object { val executor=java.util.concurrent.Executors.newSingleThreadExecutor() }
}
