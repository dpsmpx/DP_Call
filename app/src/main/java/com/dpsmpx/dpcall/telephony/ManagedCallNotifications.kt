// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.fullScreenAllowed
import com.dpsmpx.dpcall.archive.*
import java.util.UUID

/** Telecom owns ringing. These channels are silent to avoid a second ringtone.
 * No contact name or phone number in notification payload or intent identity. */
internal object ManagedCallNotifications {
    private const val ID=1030
    const val INCOMING="managed_calls_incoming"
    const val ONGOING="managed_calls_ongoing"
    const val OWNER="managed_owner"
    const val CALL="managed_call"
    const val ACTION="managed_action"
    /** Existing user channel settings are preserved by Android; do not delete/recreate blocked channels. */
    fun ensureChannels(context:Context):Boolean{
        val nm=context.getSystemService(NotificationManager::class.java)?:return false
        return runCatching{
            nm.createNotificationChannels(listOf(
                NotificationChannel(INCOMING,context.getString(R.string.managed_notif_incoming),NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(ONGOING,context.getString(R.string.managed_notif_ongoing),NotificationManager.IMPORTANCE_LOW)
            ).onEach{it.setSound(null,null);it.enableVibration(false);it.lockscreenVisibility=Notification.VISIBILITY_PRIVATE})
            true
        }.getOrDefault(false)
    }
    fun cancel(context:Context){context.getSystemService(NotificationManager::class.java)?.cancel(ID)}
    private fun action(context:Context,owner:UUID,id:UUID,action:ManagedCallAction):PendingIntent{
        val intent=Intent(context,ManagedCallActionReceiver::class.java)
            .setData(Uri.parse("dpcall-managed://action/$owner/$id/${action.name}"))
            .putExtra(OWNER,owner.toString()).putExtra(CALL,id.toString()).putExtra(ACTION,action.name)
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    const val SHOW_KEYPAD="managed_show_keypad"

    fun screenIntent(context:Context,owner:UUID,id:UUID,showKeypad:Boolean=false) =
        Intent(context,ManagedCallsActivity::class.java)
            .setData(Uri.parse("dpcall-managed://screen/$owner/$id"))
            .putExtra(OWNER,owner.toString()).putExtra(CALL,id.toString())
            .putExtra(SHOW_KEYPAD,showKeypad)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun publish(context:Context,owner:UUID,calls:List<ManagedCallSnapshot>,newRing:Boolean=true){
        val target=ManagedCallPresentation.target(calls)
        if(target==null){cancel(context);return}
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){cancel(context);return}
        val nm=context.getSystemService(NotificationManager::class.java)?:return
        if(!nm.areNotificationsEnabled()){cancel(context);return}
        if(!ensureChannels(context)){cancel(context);return}
        val incoming=target.phase==ManagedCallPhase.RINGING
        val channel=nm.getNotificationChannel(if(incoming)INCOMING else ONGOING)
        if(channel==null||channel.importance==NotificationManager.IMPORTANCE_NONE){cancel(context);return}
        val intent=screenIntent(context,owner,target.id)
        val open=PendingIntent.getActivity(context,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title=context.getString(if(incoming)R.string.managed_notif_incoming else R.string.managed_notif_ongoing)
        val person=Person.Builder().setName(title).setImportant(true).build()
        val builder=NotificationCompat.Builder(context,if(incoming)INCOMING else ONGOING)
            .setSmallIcon(R.drawable.ic_stat_call).setContentTitle(title).setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_CALL).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true).setOnlyAlertOnce(!incoming || !newRing || target.pendingCommand != null).setSilent(!incoming).setAutoCancel(false)
        if(target.pendingCommand!=null)
            builder.setContentText(context.getString(R.string.managed_lifecycle_pending))
        if(incoming&&target.pendingCommand==null){
            builder.setStyle(NotificationCompat.CallStyle.forIncomingCall(person,
                action(context,owner,target.id,ManagedCallAction.REJECT),action(context,owner,target.id,ManagedCallAction.ANSWER)))
            if (channel.importance >= NotificationManager.IMPORTANCE_HIGH && context.fullScreenAllowed()) {
                builder.setFullScreenIntent(open, true)
            }
        }else if(target.commandAllowed(ManagedCallAction.HANG_UP)){
            builder.setStyle(NotificationCompat.CallStyle.forOngoingCall(person,action(context,owner,target.id,ManagedCallAction.HANG_UP)))
        }
        try{nm.notify(ID,builder.build())}catch(_:SecurityException){cancel(context) /* permission changed; no claim of delivery */}
    }
}

/** Non-exported receiver. Immutable PendingIntent plus exact live service/call
 * token and action validation; never fall back to another call. */
class ManagedCallActionReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val owner=runCatching{UUID.fromString(intent.getStringExtra(ManagedCallNotifications.OWNER))}.getOrNull()?:return
        val id=runCatching{UUID.fromString(intent.getStringExtra(ManagedCallNotifications.CALL))}.getOrNull()?:return
        val action=runCatching{ManagedCallAction.valueOf(intent.getStringExtra(ManagedCallNotifications.ACTION).orEmpty())}.getOrNull()?:return
        ManagedCallUiBridge.notificationAction(owner,id,action)
    }
}
