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

internal fun ArchiveActivity.closePlayer() {
    val old = player
    player = null
    runCatching { old?.release() }
    runCatching { mediaSource?.close() }
    mediaSource = null
    focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
    focus = null
    ready = false
    playing = false
    playingRecord = null
    positionMs = 0
    durationMs = 0
    speed = 1f
}

private fun ArchiveActivity.requestPlaybackFocus(): Boolean {
    if(!callsPermitArchive())return false
    val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { change ->
            if (change < 0) { runCatching { player?.pause() }; playing = false }
        }.build()
    if (audioManager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
    focus = request
    return true
}

internal fun ArchiveActivity.openPlayback(record: ArchiveRecording, startAtMs: Long = 0) {
    if(!callsPermitArchive()){lock();finish();return}
    val active = archive ?: return
    if (busy || !active.isAuthorized()) return
    closePlayer()
    val stamp = generation
    busy = true
    status = null
    operation = lifecycleScope.launch {
        val pending = java.util.concurrent.atomic.AtomicReference<SeekableAudio?>()
        try {
            withContext(Dispatchers.IO) { pending.set(active.openAudio(record.id)) }
            if (stamp != generation || !active.isAuthorized()) return@launch
            val source = ArchiveMediaSource(requireNotNull(pending.getAndSet(null)))
            mediaSource = source
            val p = MediaPlayer()
            player = p
            playingRecord = record
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            p.setOnPreparedListener { prepared ->
                if (player === prepared && stamp == generation && active.isAuthorized()) {
                    durationMs = prepared.duration.coerceAtLeast(0)
                    ready = true
                    if (startAtMs > 0) seekPlayback(startAtMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                } else if (player === prepared) closePlayer()
            }
            p.setOnCompletionListener { if (player === it) { playing = false; positionMs = durationMs } }
            p.setOnErrorListener { failed, _, _ ->
                if (player === failed) { closePlayer(); status = R.string.archive_playback_error }
                true
            }
            p.setDataSource(source)
            p.prepareAsync()
        } catch (e: CancellationException) { if (stamp == generation) closePlayer(); throw e }
        catch (_: Exception) { if (stamp == generation) { closePlayer(); status = R.string.archive_playback_error } }
        finally {
            runCatching { pending.getAndSet(null)?.close() }
            if (stamp == generation) busy = false
        }
    }
}

internal fun ArchiveActivity.togglePlayback() {
    val p = player ?: return
    if (!ready || archive?.isAuthorized() != true) return
    try {
        if (p.isPlaying) { p.pause(); playing = false }
        else {
            if (focus == null && !requestPlaybackFocus()) { status = R.string.archive_playback_error; return }
            if (positionMs >= durationMs && durationMs > 0) p.seekTo(0)
            p.start(); playing = true
        }
    } catch (_: Exception) { closePlayer(); status = R.string.archive_playback_error }
}

internal fun ArchiveActivity.seekPlayback(target: Int) {
    if (!ready || archive?.isAuthorized() != true) return
    try { player?.seekTo(target.coerceIn(0,durationMs)); positionMs = target.coerceIn(0,durationMs) }
    catch (_: Exception) { closePlayer(); status = R.string.archive_playback_error }
}

internal fun ArchiveActivity.nextSpeed() {
    val p = player ?: return
    if (!ready || !playing || archive?.isAuthorized() != true) return
    val options = listOf(0.5f,1f,1.25f,1.5f,2f,3f)
    val next = options[(options.indexOf(speed)+1)%options.size]
    try { p.playbackParams = p.playbackParams.setSpeed(next); speed = next }
    catch (_: Exception) { status = R.string.archive_playback_error }
}


internal fun ArchiveActivity.playAt(record: ArchiveRecording, ms: Long) {
    if (playingRecord?.id == record.id && ready) seekPlayback(ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    else openPlayback(record,ms)
}
