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
    closeSoundComparison()
    clearAudioNavigation()
    clearPlaybackSilence()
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
    playbackRepeat=null
    playbackSeeking=false
    playbackSeekIssued=0L
    playbackResumeAfterSeek=false
}

private fun ArchiveActivity.requestPlaybackFocus(): Boolean {
    if(!callsPermitArchive())return false
    val owner=player?:return false
    val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { change ->
            if (change < 0&&player===owner) {
                cancelPlaybackRepeat(pause=true)
                disablePlaybackSilence()
                val lost=focus
                focus=null
                lost?.let{runCatching{audioManager.abandonAudioFocusRequest(it)}}
            }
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
                if (player === prepared && stamp == generation && active.isAuthorized()&&callsPermitArchive()) {
                    durationMs = prepared.duration.coerceAtLeast(0)
                    ready = true
                    if (startAtMs > 0) seekPlayback(startAtMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                } else if (player === prepared) closePlayer()
            }
            p.setOnSeekCompleteListener { completed ->
                if(player===completed&&stamp==generation&&playbackSeeking){
                    try{
                        playbackSeeking=false
                        playbackSeekIssued=0L
                        positionMs=completed.currentPosition.coerceIn(0,durationMs)
                        val resume=playbackResumeAfterSeek
                        playbackResumeAfterSeek=false
                        val loop=playbackRepeat
                        val skipped=playbackSilenceTarget
                        playbackSilenceTarget=null
                        if(skipped!=null&&!skipped.accepts(positionMs.toLong())){
                            disablePlaybackSilence()
                            cancelPlaybackRepeat(pause=true)
                            status=R.string.archive_playback_error
                        }else if(loop!=null&&!loop.contains(positionMs.toLong())){
                            cancelPlaybackRepeat(pause=true)
                            status=R.string.archive_playback_error
                        }else if(resume&&resumed&&active.isAuthorized()&&callsPermitArchive()&&focus!=null){
                            completed.start();playing=true
                        }else playing=completed.isPlaying
                    }catch(_:Exception){closePlayer();status=R.string.archive_playback_error}
                }
            }
            p.setOnCompletionListener {
                if(player===it){
                    playing=false;positionMs=durationMs
                    if(playbackRepeat!=null&&resumed&&active.isAuthorized()&&callsPermitArchive()&&focus!=null&&!playbackSeeking)
                        restartPlaybackRepeat(resume=true)
                    else if(!playbackSeeking)cancelPlaybackRepeat()
                }
            }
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
    if (!ready || !resumed || !callsPermitArchive() || playbackSeeking || archive?.isAuthorized() != true) return
    try {
        if (p.isPlaying) { p.pause(); playing = false }
        else {
            if (focus == null && !requestPlaybackFocus()) { status = R.string.archive_playback_error; return }
            val loop=playbackRepeat
            if(loop!=null&&!loop.contains(positionMs.toLong())){
                restartPlaybackRepeat(resume=true)
                return
            }
            if(positionMs>=durationMs&&durationMs>0){
                beginPlaybackSeek(0,resumeRepeat=true)
                return
            }
            p.start(); playing = true
        }
    } catch (_: Exception) { closePlayer(); status = R.string.archive_playback_error }
}

internal fun ArchiveActivity.seekPlayback(target: Int) {
    if(!ready||!resumed||!callsPermitArchive()||playbackSeeking||archive?.isAuthorized()!=true)return
    cancelPlaybackRepeat()
    disablePlaybackSilence()
    beginPlaybackSeek(target.coerceIn(0,durationMs),resumeRepeat=false)
}

private fun ArchiveActivity.beginPlaybackSeek(target:Int,resumeRepeat:Boolean){
    val p=player?:return
    if(playbackSeeking)return
    try{
        playbackSeeking=true
        playbackSeekIssued=SystemClock.elapsedRealtime()
        playbackResumeAfterSeek=resumeRepeat
        p.seekTo(target.toLong(),MediaPlayer.SEEK_CLOSEST)
        positionMs=target
    }catch(_:Exception){closePlayer();status=R.string.archive_playback_error}
}

internal fun ArchiveActivity.cancelPlaybackRepeat(pause:Boolean=false){
    playbackRepeat=null;playbackResumeAfterSeek=false
    if(pause){
        runCatching{player?.takeIf{ready&&it.isPlaying}?.pause()}
        playing=false
    }
}

internal fun ArchiveActivity.selectPlaybackRepeat(record:ArchiveRecording,index:Int,segment:TranscriptSegment){
    if(busy||!ready||!resumed||playbackSeeking||archive?.isAuthorized()!=true||!callsPermitArchive()||
        playingRecord?.id!=record.id||selectedTranscript?.first?.id!=record.id||
        selectedTranscript?.second?.segments?.getOrNull(index)!=segment)return
    val current=playbackRepeat
    val next=PlaybackRepeat.from(record.id,index,segment,durationMs.toLong())?:return
    if(current==next){cancelPlaybackRepeat();return}
    disablePlaybackSilence()
    val wasPlaying=playing
    playbackRepeat=next
    restartPlaybackRepeat(wasPlaying)
}

private fun ArchiveActivity.restartPlaybackRepeat(resume:Boolean){
    val loop=playbackRepeat?:return
    val p=player?:return
    if(!ready||!resumed||playbackSeeking||archive?.isAuthorized()!=true||!callsPermitArchive()||
        playingRecord?.id!=loop.recordingId){
        cancelPlaybackRepeat(pause=true);return
    }
    try{
        if(p.isPlaying)p.pause()
        playing=false
        beginPlaybackSeek(loop.startMs.toInt(),resume)
    }catch(_:Exception){closePlayer();status=R.string.archive_playback_error}
}

internal fun ArchiveActivity.pollPlayback(){
    val p=player?:return
    if(archive?.isAuthorized()!=true||!callsPermitArchive()){closePlayer();return}
    if(playbackSeeking){
        if(SystemClock.elapsedRealtime()-playbackSeekIssued>5000L){
            closePlayer();status=R.string.archive_playback_error
        }
        return
    }
    try{
        positionMs=p.currentPosition.coerceIn(0,durationMs)
        playing=p.isPlaying
        val loop=playbackRepeat
        if(loop!=null&&playing&&loop.boundaryReached(positionMs.toLong())){
            if(resumed)restartPlaybackRepeat(resume=true)else cancelPlaybackRepeat(pause=true)
        }else if(loop==null&&playing&&resumed&&playbackSkipSilence&&focus!=null){
            val skip=playbackSilence?.seekAt(positionMs.toLong())
            if(skip!=null){
                p.pause();playing=false
                playbackSilenceTarget=skip
                beginPlaybackSeek(skip.targetMs.toInt(),resumeRepeat=true)
            }
        }
    }catch(_:Exception){closePlayer();status=R.string.archive_playback_error}
}

internal fun ArchiveActivity.disablePlaybackSilence(){
    playbackSkipSilence=false
    if(playbackSilenceTarget!=null){
        playbackSilenceTarget=null
        playbackResumeAfterSeek=false
    }
}
internal fun ArchiveActivity.clearPlaybackSilence(){
    disablePlaybackSilence()
    playbackSilence=null
    playbackSilenceFailed=false
}
internal fun ArchiveActivity.setPlaybackSilence(enabled:Boolean){
    if(!enabled){disablePlaybackSilence();return}
    if(!ready||!resumed||busy||playbackSeeking||playbackRepeat!=null||
        archive?.isAuthorized()!=true||!callsPermitArchive()||playbackSilence?.intervals.isNullOrEmpty())return
    playbackSkipSilence=true
}

internal fun ArchiveActivity.nextSpeed() {
    val p = player ?: return
    if (!ready || !playing || playbackSeeking || !resumed || !callsPermitArchive() || archive?.isAuthorized() != true) return
    val options = listOf(0.5f,1f,1.25f,1.5f,2f,3f)
    val next = options[(options.indexOf(speed)+1)%options.size]
    try { p.playbackParams = p.playbackParams.setSpeed(next); speed = next }
    catch (_: Exception) { status = R.string.archive_playback_error }
}


internal fun ArchiveActivity.playAt(record: ArchiveRecording, ms: Long) {
    if (playingRecord?.id == record.id && ready) seekPlayback(ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    else openPlayback(record,ms)
}
