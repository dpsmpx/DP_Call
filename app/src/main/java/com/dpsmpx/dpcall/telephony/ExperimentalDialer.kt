// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.BuildConfig
import com.dpsmpx.dpcall.archive.DialInput

/** Role capability is a build contract. Actual role activation always needs explicit Android consent. */
internal object ExperimentalDialer{
    val enabled:Boolean get()=BuildConfig.EXPERIMENTAL_DIALER
    fun isHeld(context:Context):Boolean=enabled && runCatching{
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage==context.packageName
    }.getOrDefault(false)
    @Suppress("DEPRECATION")
    fun roleIntent(context:Context):Intent?{
        if(!enabled || isHeld(context))return null
        // Re-read prerequisites at the actual user action, not just from the UI snapshot.
        ManagedCallNotifications.ensureChannels(context)
        val readiness=DialerReadiness.read(context)
        if(!readiness.canRequest || (Build.VERSION.SDK_INT>=34&&readiness.fullscreen!=true))return null
        return if(Build.VERSION.SDK_INT>=29){
            val roles=context.getSystemService(RoleManager::class.java)?:return null
            if(!roles.isRoleAvailable(RoleManager.ROLE_DIALER))null
            else roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        }else Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
            .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,context.packageName)
    }
    fun settingsIntent()=Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    fun notificationSettings(context:Context)=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)
    fun channelSettings(context:Context,channel:String)=Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID,channel)
    fun fullscreenSettings(context:Context):Intent?=if(Build.VERSION.SDK_INT>=34)
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.fromParts("package",context.packageName,null))
        else null
    fun canCall(context:Context)=ContextCompat.checkSelfPermission(context,Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED

    /** All placement through Telecom. Optional account is scoped to an ordinary non-emergency
     * number and a fresh offer. A rejected token never becomes an implicit default call. */
    fun place(context:Context,raw:String,confirmedCode:String?=null,
              selection:com.dpsmpx.dpcall.archive.PreDialAccountSelection<android.telecom.PhoneAccountHandle>?=null,
              token:java.util.UUID?=null,
              fallbackPeer:com.dpsmpx.dpcall.archive.PhonePeerLink?=null,
              automaticConsent:Boolean=false):Boolean{
        val dest=DialInput.parse(raw)?:return false
        if(dest.kind==DialInput.Kind.SERVICE_CODE&&confirmedCode!=dest.value)return false
        if(!isHeld(context))return false
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.CALL_PHONE)!=PackageManager.PERMISSION_GRANTED)return false
        val telecom=context.getSystemService(TelecomManager::class.java)?:return false
        return try{
            val extras = Bundle()
            if (token != null) {
                val offered = PreDialSimAccounts.read(context, raw)
                val handle = selection?.consume(raw, token, offered.isNotEmpty(), offered.map { it.handle }) ?: return false
                if (!isHeld(context) || !canCall(context)) return false
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            // Optional suggestion metadata must never prevent an ordinary call.
            val attempt=runCatching{SimFallbackBridge.arm(context,dest.value,fallbackPeer,automaticConsent)}
                .getOrElse{SimFallbackBridge.clear();null}
            if(attempt!=null)extras.putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS,
                Bundle().apply{putString(SimFallbackBridge.TOKEN,attempt.toString())})
            telecom.placeCall(Uri.fromParts("tel",dest.value,null),extras)
            true
        }catch(_:SecurityException){SimFallbackBridge.clear();false}catch(_:RuntimeException){SimFallbackBridge.clear();false}
    }
}
