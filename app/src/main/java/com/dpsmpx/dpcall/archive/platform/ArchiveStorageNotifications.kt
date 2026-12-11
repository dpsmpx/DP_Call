// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity

/** Generic private alert. No identifiers, counts, paths or byte totals in notifications. */
internal object ArchiveStorageNotifications{
    private const val CHANNEL="archive_storage"
    private const val ID=1021
    fun cancel(context:Context){context.getSystemService(NotificationManager::class.java)?.cancel(ID)}
    fun publish(context:Context):Boolean{
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false
        val manager=context.getSystemService(NotificationManager::class.java)?:return false
        if(!manager.areNotificationsEnabled())return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL,context.getString(R.string.storage_warning_title),NotificationManager.IMPORTANCE_LOW).apply{
            lockscreenVisibility=Notification.VISIBILITY_SECRET
        })
        if(manager.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)return false
        val intent=PendingIntent.getActivity(context,ID,Intent(context,ArchiveActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return try{
            manager.notify(ID,NotificationCompat.Builder(context,CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_call)
                .setContentTitle(context.getString(R.string.storage_warning_title))
                .setContentText(context.getString(R.string.storage_warning_notification))
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setContentIntent(intent).setAutoCancel(true).setOnlyAlertOnce(true).build())
            true
        }catch(_:SecurityException){false}
    }
}
