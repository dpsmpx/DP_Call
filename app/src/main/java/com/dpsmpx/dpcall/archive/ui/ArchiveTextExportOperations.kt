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
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity.TextExportRequest
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity.TextExportSelection

internal fun ArchiveActivity.acceptTextExport(format:TranscriptExportFormat,uri:Uri?){
    val request=textExportPicker
    textExportPicker=null
    lock()
    if(request!=null&&request.format==format&&uri!=null&&uri.scheme=="content"&&callsPermitArchive()&&
        SystemClock.elapsedRealtime()-request.issued in 0..300_000L){
        textExportSelection=TextExportSelection(request,uri)
    }
}
internal fun ArchiveActivity.chooseTextExport(record:ArchiveRecording,format:TranscriptExportFormat){
    if(busy||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id||
        selectedTranscript?.second==null||textExportPicker!=null||backupPicker!=null)return
    val request=TextExportRequest(record.id,format,vault.archiveRoot.absolutePath,SystemClock.elapsedRealtime())
    lock()
    textExportPicker=request
    try{
        val name="DP_Call_transcript."+format.extension
        when(format){
            TranscriptExportFormat.TXT->textPicker.launch(name)
            TranscriptExportFormat.MARKDOWN->markdownPicker.launch(name)
            TranscriptExportFormat.JSON->jsonPicker.launch(name)
        }
    }catch(_:Exception){textExportPicker=null;status=R.string.archive_io_error}
}
private fun ArchiveActivity.runTextExport(selection:TextExportSelection){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||textExportSelection!=selection)return
    val request=selection.request
    textExportSelection=null
    if(vault.archiveRoot.absolutePath!=request.root||SystemClock.elapsedRealtime()-request.issued !in 0..300_000L){
        status=R.string.archive_text_export_failed;return
    }
    val stamp=generation
    busy=true;textExportRunning=true;status=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val cancelled={!job.isActive||!callsPermitArchive()||!active.isAuthorized()}
                if(cancelled())throw CancellationException("Export cancelled")
                requireNotNull(active.transcript(request.id))
                (contentResolver.openOutputStream(selection.uri,"wt")?:throw java.io.IOException("Destination unavailable")).buffered(8192).use{
                    active.exportTranscript(request.id,request.format,it,cancelled)
                }
                if(cancelled())throw CancellationException("Export cancelled")
            }}
            if(stamp==generation&&active.isAuthorized())status=R.string.archive_text_export_done
        }catch(e:CancellationException){if(stamp==generation)status=R.string.archive_text_export_failed;throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_text_export_failed}
        finally{if(stamp==generation){busy=false;textExportRunning=false}}
    }
}
@Composable internal fun ArchiveActivity.TextExportControls(){
    val selection=textExportSelection?:return
    ArchiveTextExportControls(selection.request.format.extension,unlocked,busy,awaitingCredential,
        onExport={runTextExport(selection)},onCancel={textExportSelection=null})
}
