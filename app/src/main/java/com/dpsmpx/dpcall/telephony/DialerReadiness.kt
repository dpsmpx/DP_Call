// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.telecom.TelecomManager
import androidx.core.app.NotificationManagerCompat
import com.dpsmpx.dpcall.archive.DialerRolePrerequisites

/** Read-only prerequisite report; legacy Android does not expose every capability. */
internal data class DialerReadiness(val roleAvailable:Boolean?,val roleHeld:Boolean,
    val notifications:Boolean,val fullscreen:Boolean?,val systemFallback:Boolean?,
    val incomingChannel:Boolean?,val ongoingChannel:Boolean?){
    val canRequest:Boolean get()=DialerRolePrerequisites.canRequest(
        ExperimentalDialer.enabled,roleHeld,roleAvailable,notifications,fullscreen,systemFallback,
        incomingChannel,ongoingChannel) &&
        (Build.VERSION.SDK_INT<29||(roleAvailable==true&&systemFallback==true)) &&
        (Build.VERSION.SDK_INT<34||fullscreen==true)

    companion object{
        fun read(context:Context):DialerReadiness{
            val telecom=context.getSystemService(TelecomManager::class.java)
            val held=runCatching{telecom?.defaultDialerPackage==context.packageName}.getOrDefault(false)
            val available=if(Build.VERSION.SDK_INT>=29)runCatching{
                context.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_DIALER)
            }.getOrNull() else null
            val fullscreen=if(Build.VERSION.SDK_INT>=34)runCatching{
                context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent()
            }.getOrNull() else null
            val fallback=if(Build.VERSION.SDK_INT>=29)runCatching{telecom?.systemDialerPackage?.let{it.isNotBlank()&&it!=context.packageName}==true}.getOrNull() else null
            val nm=context.getSystemService(NotificationManager::class.java)
            val incoming=runCatching{nm?.getNotificationChannel(ManagedCallNotifications.INCOMING)?.importance
                ?.let{it>=NotificationManager.IMPORTANCE_HIGH}}.getOrNull()
            val ongoing=runCatching{nm?.getNotificationChannel(ManagedCallNotifications.ONGOING)?.importance
                ?.let{it>NotificationManager.IMPORTANCE_NONE}}.getOrNull()
            val notifications=runCatching{NotificationManagerCompat.from(context).areNotificationsEnabled()}.getOrDefault(false)
            return DialerReadiness(available,held,notifications,fullscreen,fallback,incoming,ongoing)
        }
    }
}
