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

internal suspend fun ArchiveActivity.recentPeerSnapshot():List<PeerHistoryEntry> =
    CallLogRepository(applicationContext).snapshot().map{it.toPeerHistory()}

internal fun ArchiveActivity.saveRecentPeerHistory(){
    val active=archive?:return
    if(busy||!showSystemHistory||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    busy=true;peerSaveFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val saved=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val recent=recentPeerSnapshot()
                active.savePeerHistory(recent){!job.isActive||!callsPermitArchive()} to recent
            }}
            if(stamp==generation&&active.isAuthorized()){
                protectedPeerRows=saved.first
                recentPeerRows=saved.second
                peerHistory=saved.first
                peerArchivedCount=saved.first.size
                peerHistoryUnavailable=false
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)peerSaveFailed=true}
        finally{if(stamp==generation)busy=false}
    }
}

internal fun ArchiveActivity.configurePeerAutoArchive(enabled:Boolean){
    if(busy||!showSystemHistory||archive?.isAuthorized()!=true||!resumed||!callsPermitArchive())return
    settings.autoArchivePeerHistory=enabled
    autoArchivePeers=enabled
}

internal fun ArchiveActivity.removeProtectedPeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>){
    val active=archive?:return
    if(busy||!showSystemHistory||!active.isAuthorized()||!resumed||!callsPermitArchive()||expected!=protectedPeerRows)return
    // Explicit deletion must not be silently undone by auto-saving the recent journal.
    configurePeerAutoArchive(false)
    val stamp=generation
    busy=true;peerSaveFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val saved=active.removePeerHistory(expected,indices){!job.isActive||!callsPermitArchive()}
                val recent=try{recentPeerSnapshot()}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                val view=if(recent==null)null else try{ArchivedPeerHistory.view(saved,recent){job.ensureActive();if(!active.isAuthorized())throw SecurityException("Archive locked")}}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                Triple(saved,recent,view)
            }}
            if(stamp==generation&&active.isAuthorized()){
                protectedPeerRows=result.first
                recentPeerRows=result.second
                peerArchivedCount=result.first.size
                peerHistory=result.third?:result.first
                peerHistoryUnavailable=result.third==null
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)peerSaveFailed=true}
        finally{if(stamp==generation)busy=false}
    }
}

internal fun ArchiveActivity.removeRecentPeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>){
    val active=archive?:return
    if(busy||!showSystemHistory||!active.isAuthorized()||!resumed||!callsPermitArchive()||expected!=recentPeerRows)return
    val stamp=generation
    busy=true;peerSaveFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                job.ensureActive()
                if(!active.isAuthorized()||!callsPermitArchive())throw SecurityException("Archive locked")
                val saved=active.peerHistory{!job.isActive||!callsPermitArchive()}
                val recent=CallLogRepository(applicationContext).removeSelected(expected,indices){
                    job.ensureActive()
                    if(!active.isAuthorized()||!callsPermitArchive())throw SecurityException("Archive locked")
                }.map{it.toPeerHistory()}
                val view=try{ArchivedPeerHistory.view(saved,recent){job.ensureActive();if(!active.isAuthorized())throw SecurityException("Archive locked")}}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                Triple(saved,recent,view)
            }}
            if(stamp==generation&&active.isAuthorized()){
                protectedPeerRows=result.first
                recentPeerRows=result.second
                peerArchivedCount=result.first.size
                peerHistory=result.third?:result.first
                peerHistoryUnavailable=result.third==null
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)peerSaveFailed=true}
        finally{if(stamp==generation)busy=false}
    }
}
