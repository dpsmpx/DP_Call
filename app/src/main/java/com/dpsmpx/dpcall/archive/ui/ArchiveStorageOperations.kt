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

internal fun ArchiveActivity.refreshStorage(openDialog:Boolean){
    val active=archive ?: return
    if(busy||!active.isAuthorized())return
    val stamp=generation
    val selectedVault=vault
    if(openDialog)storageDialog=true
    busy=true
    storageUsage=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val usage=withContext(Dispatchers.IO){
                ArchiveActivity.WRITER.withLock{selectedVault.totalStorage{if(!job.isActive||!active.isAuthorized()||!callsPermitArchive())throw CancellationException("Storage scan cancelled")}}
            }
            if(stamp==generation && active.isAuthorized()){
                storageUsage=usage
                val warning=storageThresholds.evaluate(usage)
                if(!warning.any)ArchiveStorageNotifications.cancel(this@refreshStorage)
                else if(storageNotifications&&!storageAlertSent)
                    storageAlertSent=ArchiveStorageNotifications.publish(this@refreshStorage)
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}

@Composable internal fun ArchiveActivity.StorageDialog(){
    ArchiveStorageDialog(busy,storageUsage,storageThresholds,storageNotifications,
        onArchiveLimit={storageThresholds=storageThresholds.copy(archiveMiB=it);settings.storageThresholds=storageThresholds},
        onFreeLimit={storageThresholds=storageThresholds.copy(freeMiB=it);settings.storageThresholds=storageThresholds},
        onNotifications={
            storageNotifications=it;settings.storageNotifications=it
            if(!it)ArchiveStorageNotifications.cancel(this@StorageDialog)
            else storageAlertSent=false
        },
        onRefresh={refreshStorage(true)},onDismiss={storageDialog=false},onCancel={operation?.cancel()})
}
