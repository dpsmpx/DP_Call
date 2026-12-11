// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.telecom.TelecomManager
import androidx.core.app.NotificationManagerCompat

/** Read-only prerequisite report. This build deliberately does not request the
 * role or declare the in-call service/dial intent filter. */
internal data class DialerReadiness(val roleAvailable:Boolean?,val roleHeld:Boolean,
    val notifications:Boolean,val fullscreen:Boolean?,val systemFallback:Boolean?){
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
            return DialerReadiness(available,held,NotificationManagerCompat.from(context).areNotificationsEnabled(),fullscreen,fallback)
        }
    }
}
