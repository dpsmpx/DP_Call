// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import androidx.compose.material.icons.filled.Memory
import com.dpsmpx.dpcall.ui.components.Disclosure
import com.dpsmpx.dpcall.ui.components.DpDialog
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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.SoundChannel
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

/** The controls above a list can exceed the viewport, particularly at large font scales.
 * Keep each lazy list bounded by the actual space below the app bar. */
@Composable
internal fun ArchiveBody(padding:PaddingValues, scroll:ScrollState,
                        content:@Composable ColumnScope.(Modifier)->Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(padding).imePadding()
        .padding(horizontal = 14.dp, vertical = 4.dp), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
        val listModifier=Modifier.heightIn(max=maxHeight)
        Column(Modifier.widthIn(max = 780.dp).fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content(listModifier)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchiveTopBar(
    unlocked: Boolean, tools: Boolean, modelsEnabled: Boolean, taskReturn: Boolean, busy: Boolean,
    onTasks: () -> Unit, onClose: () -> Unit, onModels: () -> Unit, onTools: (Boolean) -> Unit, onLock: () -> Unit
) {
    TopAppBar(
        title = { if (!taskReturn) Text(stringResource(R.string.phone_archive), maxLines = 1) },
        navigationIcon = {
            if (taskReturn) TaskSourceBack(busy, onTasks)
            else IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
        },
        actions = {
            IconButton(onClick = onModels, enabled = modelsEnabled) {
                Icon(Icons.Default.Memory, stringResource(R.string.archive_models))
            }
            if (unlocked) {
                IconToggleButton(checked = tools, onCheckedChange = onTools) {
                    Icon(Icons.Default.Tune, stringResource(R.string.archive_tools))
                }
                IconButton(onClick = onLock) { Icon(Icons.Default.Lock, stringResource(R.string.archive_lock)) }
            }
        }
    )
}

@Composable internal fun ArchiveActivity.Content() {
    val backgroundRunning by BackgroundAsrCoordinator.active.collectAsState()
    var tools by remember(generation, unlocked) { mutableStateOf(false) }
    var filters by remember(generation, unlocked) { mutableStateOf(false) }
    Scaffold(topBar = {
        ArchiveTopBar(unlocked, tools, !busy && !backgroundRunning, taskReturn, busy,
            onTasks = ::showTasks, onClose = { finish() }, onModels = ::models,
            onTools = { tools = it }, onLock = { lock() })
    }) { padding ->
        // Preserve the search viewport on return without storing archive state in a Bundle.
        val searchScroll=remember(generation){ScrollState(0)}
        val taskViewport=rememberTaskViewport(generation,unlocked && (taskMode || taskReturn))
        val scroll=when {
            taskMode -> taskViewport.scroll
            searchMode && selectedTranscript==null -> searchScroll
            else -> remember(generation,unlocked,selectedTranscript?.first?.id){ScrollState(0)}
        }
        LaunchedEffect(status,scroll){if(status!=null)scroll.scrollTo(0)}
        LaunchedEffect(tools) { if (unlocked && tools) scroll.scrollTo(0) }
        ArchiveBody(padding,scroll) { listModifier ->
            status?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!unlocked) {
                ArchiveUnlockPanel(backgroundRunning,busy,timeout,passwordMode,createPassword,
                    canUnlock=!busy&&!backgroundRunning&&!recoveryAwaiting&&recoveryPermit==null,
                    onCancelBackground={BackgroundAsrCoordinator.revoke()},
                    onTimeout={choice->timeout=choice;settings.timeoutMinutes=choice},
                    onPassword=::submitPassword,onUnlock=::beginUnlock)
                Disclosure(stringResource(R.string.ui_recovery), tools) { tools = it }
            }
            if (tools || backupRunning || backupSelection != null || backupReport != null) BackupControls()
            TextExportControls()
            if (tools || generationInventory != null || emergencyPlan != null || recoveryAwaiting || recoveryPermit != null) GenerationControls()
            if (unlocked) {
                soundComparison?.let { ArchiveComparisonDialog(it, ::closeSoundComparison) }
                transcriptReview?.let { review ->
                    key(review) {
                        TranscriptVersionDialog(requireNotNull(review.current), review.candidate,
                            review.restoring, review.unchanged, review.displacesPrevious, busy,
                            accept = { acceptTranscriptVersion(review) },
                            keep = { if (!busy) transcriptReview = null })
                    }
                }
                if (showPendingRecordings) PendingRecordingsDialog()
                if (showSystemHistory) SystemHistoryDialog()
                if (storageDialog) StorageDialog()
                if (tools) TextButton(enabled=!busy,onClick={showAutoSettings=true}){Text(stringResource(R.string.archive_auto_asr_settings))}
                ArchiveAsrStatus(autoAsr.mode,autoPowerBlock,catalogFailures,asrQueueUnavailable,busy,
                    onRetry=::retryAsrRecovery)
                if (tools || asrQueueUnavailable || catalogFailures > 0) TextButton(enabled=!busy,onClick={diagnoseAsr(false)}){Text(stringResource(R.string.archive_asr_diagnostic))}
                if(showAsrDiagnostic)ArchiveAsrDiagnosticDialog(busy,diagnosticProgress,asrDiagnostic,
                    catalogFailures,asrQueueUnavailable,onDismiss={showAsrDiagnostic=false},
                    onRequestQuarantine={confirmQuarantine=true},onFullDiagnostic={diagnoseAsr(true)},
                    onCancel={operation?.cancel()})
                if(confirmQuarantine)ArchiveAsrQuarantineDialog(busy,
                    onConfirm={confirmQuarantine=false;quarantineAsrQueue()},
                    onDismiss={confirmQuarantine=false})
                if(autoQueueWarning&&!asrQueueUnavailable)Text(stringResource(R.string.archive_auto_asr_deferred),style=MaterialTheme.typography.bodySmall)
                if(showAutoSettings)ArchiveAutoAsrSettingsDialog(autoAsr,busy,asrReminderEnabled,
                    onMode={mode->updateAutoAsr(autoAsr.copy(mode=mode))},
                    onHourDelta={delta->updateAutoAsr(autoAsr.copy(hour=(autoAsr.hour+delta+24)%24))},
                    onCharging={updateAutoAsr(autoAsr.copy(chargingOnly=it))},onReminder=::toggleAsrReminder,
                    onBattery={updateAutoAsr(autoAsr.copy(minimumBattery=it))},
                    onDismiss={showAutoSettings=false},onClose={showAutoSettings=false;maybeAutoAsr()})
                pendingQueue?.let { q ->
                    ArchiveAsrQueuePanel(q,rows,busy,onResume={runBatch()},onSkip={confirmSkip=it},
                        onClear={confirmClear=true},onBackground={confirmBackgroundAsr=it})
                }
                confirmBackgroundAsr?.let{q->
                    ArchiveBackgroundAsrConfirmation(busy,onConfirm={confirmBackgroundAsr=null;startBackgroundAsr(q)},
                        onDismiss={confirmBackgroundAsr=null})
                }
                finishedQueue?.takeIf{pendingQueue==null}?.let{q->
                    ArchiveFinishedQueue(q,onDismiss={finishedQueue=null})
                }
                confirmSkip?.let{q->
                    ArchiveSkipQueueConfirmation(busy,onConfirm={confirmSkip=null;changeQueue(true,q)},
                        onDismiss={confirmSkip=null})
                }
                if(confirmClear)ArchiveClearQueueConfirmation(
                    onConfirm={confirmClear=false;changeQueue(false)},onDismiss={confirmClear=false})
                if(transcribing)ArchiveTranscriptionProgress(asrSegments,onCancel={operation?.cancel()})
                ArchiveModeSelector(!taskMode&&!searchMode&&selectedTranscript==null,searchMode,taskMode,busy,
                    onRecordings={taskMode=false;searchMode=false;selectedTranscript=null;clearTranscriptNavigation()},
                    onSearch={if(searchReturn)returnToSearch()else{
                        taskMode=false;searchMode=true;selectedTranscript=null;clearTranscriptNavigation()
                    }},
                    onTasks=::showTasks)
                if (!taskMode && !searchMode && selectedTranscript == null && playingRecord == null && !transcribing) {
                    val storageWarning = storageUsage?.let { storageThresholds.evaluate(it) }
                    if (tools || rows.isEmpty() || scanning || importing || preview != null || confirmAutoImport ||
                        requestedHistoryScope != null || storageWarning?.freeLow == true || storageWarning?.archiveHigh == true) {
                        ArchiveImportPanel(busy,storageUsage,storageThresholds,requestedHistoryScope!=null,
                            hasFolder,catalogFailures,autoImportOnUnlock,confirmAutoImport,scanning,preview,
                            importing,progress,rows.size,onStorage={refreshStorage(true)},onHistory=::openSystemHistory,
                            onPending=::showPending,onChooseFolder=::chooseFolder,onScan={scan()},
                            onAutoImport={enabled->if(enabled)confirmAutoImport=true else{
                                settings.autoImportOnUnlock=false;autoImportOnUnlock=false
                            }},onConfirmAutoImport={
                                confirmAutoImport=false;settings.autoImportOnUnlock=true;autoImportOnUnlock=true
                            },onDismissAutoImport={confirmAutoImport=false},onCancel={operation?.cancel()},onImport=::importBatch)
                    }
                }
                playingRecord?.let { record ->
                    ArchivePlaybackPanel(record,ready,playing,positionMs,durationMs,speed,playbackSeeking,playbackRepeat!=null,
                        player=player, navigationOpen=audioNavigationOpen,
                        onToggle=::togglePlayback,onSeek=::seekPlayback,onSpeed=::nextSpeed,
                        onCancelRepeat={cancelPlaybackRepeat(pause=playbackSeeking)},onClose=::closePlayer,
                        skipSilence=playbackSkipSilence,canSkipSilence=!playbackSilence?.intervals.isNullOrEmpty()&&playbackRepeat==null&&!busy,
                        onSkipSilence=::setPlaybackSilence)
                    var playbackTools by remember(record.id) { mutableStateOf(false) }
                    if (ready) Disclosure(stringResource(R.string.ui_playback), playbackTools) { playbackTools = it }
                    if (playbackTools) {
                        if (ready) {
                            key(record.id) {
                                ArchiveSoundPicker(playbackSound, playback = true,
                                    enabled = !busy && !playbackSeeking && durationMs > 0, apply = ::applyPlaybackSound)
                            }
                            TextButton(enabled = !busy && !playbackSeeking && durationMs > 0,
                                onClick = { compareRecordingSound(record) }) {
                                Text(stringResource(R.string.archive_compare_sound))
                            }
                        }
                        TextButton(enabled=ready&&!busy&&!playbackSeeking,onClick={openAudioNavigation(record)}){
                            Text(stringResource(R.string.home_audio_navigation))
                        }
                    }
                    if(audioNavigationOpen)AudioNavigationDialog(record,positionMs,durationMs,audioBookmarks,
                        audioNavigationRunning||busy||playbackSeeking,audioNavigationFailed,
                        onReload={reloadAudioBookmarks(record)},
                        onSave={expected,draft->saveAudioBookmark(record,expected,draft)},
                        onSeek={ms->clearAudioNavigation();seekPlayback(ms)},
                        onExport={range,format->chooseRangeExport(record,range,format)},onDismiss=::clearAudioNavigation,
                        silence=playbackSilence,silenceFailed=playbackSilenceFailed,
                        onSilence={loadPlaybackSilence(record)})
                }
                val editor = privateEditor ?: taskProposal?.let { proposal ->
                    PrivateEditorRequest(Task(proposal.id.toString(),proposal.title,proposal.note),proposal.kind,proposal=proposal)
                }
                if (editor != null) PrivateTaskEditor(editor,
                    onDismiss={privateEditor=null;taskProposal=null},
                    onSave={draft,kind ->
                        privateEditor=null
                        taskProposal=null
                        taskWork { active ->
                            when {
                                editor.proposal!=null -> active.confirmTask(editor.proposal.copy(kind=kind),
                                    draft.applyTo(editor.initial),System.currentTimeMillis())
                                editor.existing -> active.editTask(editor.initial.id,draft,kind)
                                else -> active.createTask(draft,kind,System.currentTimeMillis())
                            }
                        }
                    })
                recordingLabelTarget?.let{record->
                    RecordingLabelDialog(record,recordingLabelValue,recordingLabelLoaded,busy,recordingLabelFailed,
                        recordingLabelSuggestion,recordingLabelSuggestionFinished,recordingLabelSuggestionFailed,
                        onSuggest={suggestRecordingLabel(record)},onOpenSource={openRecordingLabelSource(record,it)},
                        onReload={readRecordingLabel(record)},onSave={expected,draft->saveRecordingLabel(record,expected,draft)},
                        onDismiss=::closeRecordingLabel)
                }
                val selected = selectedTranscript
                if (taskMode) {
                    ArchiveTaskPanel(listModifier,taskLedger,rows,busy,remindersEnabled,confirmReminders,evidenceReview,removeTaskId,
                        onConfirmReminders={confirmReminders=it},onToggleReminders=::toggleReminders,
                        onNewTask={privateEditor=PrivateEditorRequest(Task(UUID.randomUUID().toString(),""),CallTaskKind.TASK)},
                        onEdit={privateEditor=it},
                        onToggleDone={id,done->taskWork{if(done)it.reopenTask(id) else it.completeTask(id,LocalDate.now(),System.currentTimeMillis())}},
                        onRemoveTarget={removeTaskId=it},onRemove={id->taskWork{it.removeTask(id)}},
                        onSource=::accessTaskSource,onCloseReview={evidenceReview=null},viewport=taskViewport)
                } else if (selected != null) {
                    val (record, transcript) = selected
                    Text(record.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    var details by remember(record.id) { mutableStateOf(false) }
                    var asrNoise by remember(record.id) { mutableStateOf(NoiseLevel.OFF) }
                    var normalize by remember(record.id) { mutableStateOf(false) }
                    if (transcript != null) {
                        textEdit?.let{(index,segment)->
                            key(record.id,index,segment){
                                TranscriptCorrectionDialog(segment, transcript.originalTexts[index], busy, asrNoise, normalize,
                                    recognize = { noise, gain -> retryPhrase(record, index, segment, noise, gain) },
                                    save = { text -> textEdit = null; correctTranscript(record, index, segment, text) },
                                    dismiss = { textEdit = null })
                            }
                        }
                    }
                    if (transcript != null && !searchReturn && !taskReturn && transcriptAnchor == null && !transcribing) {
                        TextButton(enabled = !busy, onClick = { details = !details }) {
                            Icon(if (details) Icons.AutoMirrored.Filled.Article else Icons.Default.Tune, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (details) R.string.archive_read else R.string.archive_transcript_tools))
                        }
                        if (!details) {
                            TranscriptReader(listModifier, transcript, !busy && !playbackSeeking,
                                if (ready && playingRecord?.id == record.id) positionMs.toLong() else null,
                                onEdit = { index -> textEdit = index to transcript.segments[index] },
                                onTracking = { followingWords = it },
                                onListen = { index, ordinal -> listenToWord(record, transcript, index, ordinal) },
                                onPlay = { playAt(record, it) })
                            return@ArchiveBody
                        }
                    }
                    TextButton(enabled=!busy,onClick={openRecordingLabel(record)}){
                        Text(stringResource(R.string.home_recording_labels))
                    }
                    if(searchReturn)TextButton(enabled=!busy,onClick=::returnToSearch){
                        Text(stringResource(R.string.home_search_back))
                    }
                    var recognition by remember(record.id) { mutableStateOf(false) }
                    if (transcript != null) Disclosure(stringResource(R.string.ui_recognition), recognition) { recognition = it }
                    if (transcript == null || recognition) {
                        key(record.id) {
                            ArchiveSoundPicker(SoundChannel(asrNoise), playback = false, enabled = !busy) { asrNoise = it.noise }
                        }
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=normalize,onCheckedChange={normalize=it},enabled=!busy)
                            Text(stringResource(R.string.archive_asr_normalize))
                        }
                        Text(stringResource(R.string.archive_asr_normalize_note),style=MaterialTheme.typography.bodySmall)
                        signalQuality?.takeIf{it.first==record.id}?.second?.let{q->
                            Text(stringResource(R.string.archive_asr_signal_quality,q.rmsDbfs,q.peakPercent,q.quietPercent,q.fullScalePercent),
                                style=MaterialTheme.typography.bodySmall)
                            Text(stringResource(if(q.normalized)R.string.archive_asr_signal_normalized else R.string.archive_asr_signal_baseline),
                                style=MaterialTheme.typography.bodySmall)
                        }
                        asrPerformance?.takeIf{it.id==record.id}?.let{report->
                            Text(stringResource(R.string.archive_filter_last, stringResource(report.noise.archiveLabel)),
                                style = MaterialTheme.typography.bodySmall)
                            val p=report.performance
                            Text(stringResource(R.string.archive_asr_timing,report.setupNanos/1e9,p.processingSeconds,p.audioSeconds),
                                style=MaterialTheme.typography.bodySmall)
                            p.realTimeFactor?.let{rtf->
                                Text(stringResource(R.string.archive_asr_rtf,rtf),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(stringResource(if(report.diarized)R.string.archive_asr_timing_speaker else R.string.archive_asr_timing_plain),
                                style=MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { transcribe(record,normalize=normalize,noise=asrNoise) }, enabled = !busy) {
                            Text(stringResource(if (transcript == null) R.string.archive_transcribe else R.string.archive_retranscribe))
                        }
                        if (previousTranscriptFor == record.id && transcript != null) {
                            TextButton(enabled = !busy, onClick = ::reviewPreviousTranscript) {
                                Text(stringResource(R.string.archive_version_compare))
                            }
                        }
                        if(speakerAvailable) Button(enabled=!busy,onClick={confirmDiarization=true}) { Text(stringResource(R.string.archive_diarize)) }
                    }
                    if(confirmDiarization) DpDialog(onDismissRequest={confirmDiarization=false},
                        title={Text(stringResource(R.string.archive_diarize))},text={Text(stringResource(R.string.archive_diarize_confirm))},
                        confirmButton={TextButton(onClick={confirmDiarization=false;transcribe(record,true,normalize,asrNoise)}){Text(stringResource(R.string.archive_diarize))}},
                        dismissButton={TextButton(onClick={confirmDiarization=false}){Text(stringResource(R.string.close))}})
                    if (transcript == null) Text(stringResource(R.string.archive_transcript_missing))
                    else {
                        if (recognition) Text(transcript.model.id,style = MaterialTheme.typography.bodySmall)
                        var exportMenu by remember(record.id){mutableStateOf(false)}
                        Box{
                            TextButton(enabled=!busy,onClick={exportMenu=true}){Text(stringResource(R.string.archive_text_export))}
                            DropdownMenu(expanded=exportMenu,onDismissRequest={exportMenu=false}){
                                TranscriptExportFormat.transcriptFormats.forEach{format->DropdownMenuItem(text={Text(format.extension.uppercase(java.util.Locale.ROOT))},onClick={exportMenu=false;chooseTextExport(record,format)})}
                            }
                        }
                        Text(stringResource(if(transcript.diarization!=null) R.string.archive_speaker_experimental_notice else R.string.archive_speaker_manual_notice),style=MaterialTheme.typography.bodySmall)
                        var reviewFilter by remember(record.id) { mutableStateOf(SpeakerReviewFilter.ALL) }
                        val summary=remember(transcript){DiarizationSummary.from(transcript)}
                        val run=transcript.diarization
                        if(run!=null) {
                            Text(stringResource(R.string.archive_speaker_review_summary,summary.automaticallyLabeled,summary.total,summary.reviewed,summary.changed),
                                style=MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.archive_speaker_review_note),style=MaterialTheme.typography.bodySmall)
                        }
                        val reviewOptions=if(run==null) listOf(SpeakerReviewFilter.ALL,SpeakerReviewFilter.UNKNOWN) else SpeakerReviewFilter.entries.toList()
                        val effectiveFilter=reviewFilter.takeIf{it in reviewOptions} ?: SpeakerReviewFilter.ALL
                        val visibleSegments=remember(transcript,effectiveFilter){SpeakerReview.indices(transcript,effectiveFilter)}
                        Text(stringResource(R.string.archive_text_corrected_count,transcript.originalTexts.size),style=MaterialTheme.typography.bodySmall)
                        speakerEdit?.let { (index,segment) ->
                            DpDialog(onDismissRequest={speakerEdit=null},title={Text(stringResource(R.string.archive_speaker_edit))},
                                text={Column { PrivateChoice(stringResource(R.string.archive_speaker_edit),SpeakerLabels.number(segment.speaker) ?: 0,(0..SpeakerLabels.MAX_SPEAKERS).toList(),
                                    { if(it==0) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,it) }) { number ->
                                    speakerEdit=null;changeSpeaker(record,index,segment,number.takeIf{it>0})
                                } }},confirmButton={TextButton(onClick={speakerEdit=null}){Text(stringResource(R.string.close))}})
                        }
                        var analysis by remember(record.id) { mutableStateOf(false) }
                        Disclosure(stringResource(R.string.ui_summary), analysis) { analysis = it }
                        if (analysis) ActionFlow {
                            TextButton(enabled=!busy,onClick={openAnalysisTemplates(record)}){Text(stringResource(R.string.archive_notes_title))}
                            TextButton(enabled=!busy,onClick={clearQuestion();questionOpen=true}){Text(stringResource(R.string.archive_question_title))}
                            TextButton(enabled=!busy,onClick={clearQuestion();relatedOpen=true}){Text(stringResource(R.string.archive_related_title))}
                            TextButton(enabled=!busy,onClick={clearQuestion();comparisonOpen=true}){
                                Text(stringResource(R.string.home_compare_title))
                            }
                            Button(enabled=!busy,onClick={findTaskSuggestions(record)}) { Text(stringResource(R.string.archive_suggest_tasks)) }
                        }
                        if(questionOpen)ConversationQuestionDialog(questionReport,analysisRunning,questionFailed,
                            localReply=localReply,onLocal={query,model->askLocalModel(record,query,model)},
                            onQuery={askConversation(record,it)},onClear={questionReport=null;questionFailed=false;localReply=null},
                            onCancel={operation?.cancel()},onPlay={ms->clearQuestion();playAt(record,ms)},onDismiss=::clearQuestion)
                        if(relatedOpen)RelatedConversationsDialog(relatedReport,analysisRunning,relatedFailed,
                            onSearch={findRelated(record,it)},onClear={relatedReport=null;relatedFailed=false},onCancel={operation?.cancel()},
                            onPlay={id,ms->navigateRelated(id,ms)},onOpen={id->navigateRelated(id,null)},onDismiss=::clearQuestion)
                        if(comparisonOpen)ConversationComparisonDialog(record,rows,comparisonReport,analysisRunning,comparisonFailed,
                            onCompare={other->compareConversations(record,other)},
                            onClear={comparisonReport=null;comparisonFailed=false},
                            onCancel={operation?.cancel()},onDismiss=::clearQuestion)
                        if(analysisRunning)TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}
                        if(notesTemplateOpen)ConversationNotesDialog(
                            conversationNotes?.takeIf{it.recordingId==record.id},analysisRunning,notesSourceChanged,
                            saved=savedAnalysisTemplates,savedFailed=savedAnalysisTemplatesFailed,
                            onRefresh={refreshAnalysisTemplates(record)},onSave={expected,draft->saveAnalysisTemplate(record,expected,draft)},
                            onAnalyze={template->analyzeConversation(record,template)},
                            onClear={conversationNotes=null;notesSourceChanged=false;localReply=null},
                            localReply=localReply,onReview={template,model->reviewAgreements(record,template,model)},
                            onOpen={note->openConversationNote(record,note)},
                            onReviewQuestion={note->openConversationNote(record,note,asQuestion=true)},
                            onExport={template,report,format->chooseAnalysisExport(record,template,report,format)},
                            onCancel={operation?.cancel()},onDismiss=::clearQuestion)
                        val suggestions=suggestionBatch?.takeIf{suggestionRecord==record.id}
                        if(suggestions!=null) {
                            Text(stringResource(R.string.archive_suggestion_notice),style=MaterialTheme.typography.bodySmall)
                            if(suggestions.items.any{it.proposal.kind==CallTaskKind.OPEN_QUESTION})
                                Text(stringResource(R.string.archive_notes_open_notice),style=MaterialTheme.typography.bodySmall)
                            if(suggestions.items.isEmpty()) Text(stringResource(R.string.archive_suggestion_none))
                            if(suggestions.truncated) Text(stringResource(R.string.archive_suggestion_limit))
                            TextButton(onClick={suggestionBatch=null;suggestionRecord=null}) { Text(stringResource(R.string.close)) }
                        }
                        if(suggestions==null) {
                            PrivateChoice(stringResource(R.string.archive_speaker_review_filter),effectiveFilter,reviewOptions,
                                { filter -> stringResource(when(filter){
                                    SpeakerReviewFilter.ALL -> R.string.archive_speaker_all
                                    SpeakerReviewFilter.UNKNOWN -> R.string.archive_speaker_unknown
                                    SpeakerReviewFilter.UNREVIEWED -> R.string.archive_speaker_unreviewed
                                    SpeakerReviewFilter.REVIEWED -> R.string.archive_speaker_reviewed
                                    SpeakerReviewFilter.CHANGED -> R.string.archive_speaker_changed
                                }) }) {reviewFilter=it}
                            if(visibleSegments.isEmpty() && transcript.segments.isNotEmpty()) Text(stringResource(R.string.archive_speaker_no_segments))
                        }
                        if (transcript.segments.isEmpty()) Text(stringResource(R.string.archive_no_speech))
                        val transcriptListState=remember(record.id){LazyListState()}
                        val timeline=remember(transcript){TranscriptPlaybackIndex(transcript)}
                        val activeIndex=if(ready&&playingRecord?.id==record.id)timeline.activeAt(positionMs.toLong()) else null
                        var followPlayback by remember(record.id){mutableStateOf(false)}
                        if(ready&&playingRecord?.id==record.id&&suggestions==null){
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Checkbox(checked=followPlayback,onCheckedChange={followPlayback=it})
                                Text(stringResource(R.string.home_playback_follow))
                            }
                        }
                        LaunchedEffect(record.id,activeIndex,followPlayback,visibleSegments,suggestions,transcriptAnchor){
                            if(followPlayback&&activeIndex!=null&&suggestions==null&&transcriptAnchor==null){
                                val target=visibleSegments.binarySearch(activeIndex)
                                if(target>=0&&transcriptListState.layoutInfo.visibleItemsInfo.none{it.index==target})
                                    transcriptListState.scrollToItem(target)
                            }
                        }
                        // Keep the marker after scrolling, and drop it on any transcript change.
                        val taskSourceIndex=remember(record.id,transcript,taskReturn){if(taskReturn) transcriptAnchor else null}
                        val searchSourceIndex = remember(record.id, transcript, searchReturn) {
                            if (searchReturn) transcriptAnchor else null
                        }
                        val anchor=transcriptAnchor
                        LaunchedEffect(record.id,anchor,visibleSegments,suggestions){
                            if(anchor!=null&&suggestions==null){
                                val target=visibleSegments.indexOf(anchor)
                                if(target>=0){
                                    transcriptListState.scrollToItem(target)
                                    scroll.scrollTo(scroll.maxValue)
                                    transcriptAnchor=null
                                }
                            }
                        }
                        LazyColumn(listModifier,state=transcriptListState,verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if(suggestions!=null) items(suggestions.items,key={it.proposal.id.toString()}) { candidate ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(stringResource(archiveTaskKindLabel(candidate.proposal.kind)),style=MaterialTheme.typography.titleSmall)
                                        Text(candidate.quote)
                                        TextButton(enabled=!busy,onClick={playAt(record,candidate.proposal.evidence.startMs)}) {
                                            Text(archiveFormatTime(candidate.proposal.evidence.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())+" · "+stringResource(R.string.archive_play))
                                        }
                                        ActionFlow {
                                            TextButton(enabled=!busy,onClick={taskProposal=candidate.proposal}) { Text(stringResource(R.string.archive_suggestion_review)) }
                                            TextButton(enabled=!busy,onClick={suggestionBatch=suggestionBatch?.let{it.copy(items=it.items.filterNot{row->row.proposal.id==candidate.proposal.id})}}) { Text(stringResource(R.string.archive_suggestion_dismiss)) }
                                        }
                                    }
                                }
                            }
                            if(suggestions==null) items(visibleSegments,key={it}) { index ->
                                val segment=transcript.segments[index]
                                val active=activeIndex==index
                                val repeating=playbackRepeat?.let{it.recordingId==record.id&&it.segmentIndex==index}==true
                                val canRepeat=ready&&playingRecord?.id==record.id&&
                                    PlaybackRepeat.from(record.id,index,segment,durationMs.toLong())!=null
                                Surface(color=if(active)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                    shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()){
                                Column {
                                    if(index==taskSourceIndex)Text(stringResource(R.string.archive_task_source_marker),
                                        color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
                                    if(active)Text(stringResource(R.string.home_playback_current),style=MaterialTheme.typography.labelSmall)
                                    TextButton(enabled = !busy&&!playbackSeeking,onClick = { playAt(record,segment.startMs) }) {
                                        val prefix = archiveFormatTime(segment.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) + " · "
                                        if (index == searchSourceIndex) {
                                            val input = searchInput
                                            TranscriptMatchText(segment.text, remember(input) { TranscriptHighlights(input) }, prefix)
                                        } else Text(prefix + segment.text)
                                    }
                                    if(canRepeat)TextButton(enabled=!busy&&!playbackSeeking,onClick={selectPlaybackRepeat(record,index,segment)}){
                                        Text(stringResource(if(repeating)R.string.home_playback_repeat_stop else R.string.home_playback_repeat))
                                    }
                                    if(index in transcript.originalTexts)Text(stringResource(R.string.archive_text_corrected),style=MaterialTheme.typography.bodySmall)
                                    TextButton(enabled=!busy,onClick={textEdit=index to segment}){Text(stringResource(R.string.archive_text_edit))}
                                    if(run!=null) {
                                        val reviewed=index in run.reviewed
                                        val original=run.originalLabels[index]
                                        val label=if(original==null) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,original)
                                        Text(stringResource(if(reviewed) R.string.archive_speaker_reviewed_original else R.string.archive_speaker_estimated_original,label),
                                            style=MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(enabled=!busy,onClick={speakerEdit=index to segment}) {
                                        val number=SpeakerLabels.number(segment.speaker)
                                        val label=if(number==null) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,number)
                                        Text(if(run!=null && index !in run.reviewed) stringResource(R.string.archive_speaker_review_action,label) else label)
                                    }
                                    TextButton(enabled=!busy,onClick={
                                        taskProposal=TaskProposal(UUID.randomUUID(),CallTaskKind.TASK,segment.text.take(Task.MAX_TITLE),
                                            evidence=TaskEvidence(record.id,segment.startMs,segment.endMs),sourceFingerprint=TaskSourceFingerprint.of(segment))
                                    }) { Text(stringResource(R.string.archive_task_from_segment)) }
                                }
                                }
                            }
                        }
                    }
                } else if (searchMode) {
                    TextButton(enabled=!busy,onClick={clearQuestion();archiveQuestionOpen=true}){Text(stringResource(R.string.archive_question_all))}
                    if(archiveQuestionOpen)ArchiveQuestionDialog(archiveQuestionReport,analysisRunning,archiveQuestionFailed,
                        onQuery=::askArchive,onClear={archiveQuestionReport=null;archiveQuestionFailed=false},onCancel={operation?.cancel()},
                        onPlay={id,ms->
                            val record=rows.firstOrNull{it.id==id}
                            clearQuestion()
                            if(record!=null&&archive?.isAuthorized()==true&&callsPermitArchive())playAt(record,ms)
                            else status=R.string.archive_io_error
                        },onDismiss=::clearQuestion)
                    SavedSearchButton()
                    ArchiveSearchPanel(listModifier,rows,searchReport,busy,
                        input=searchInput,position=searchPosition,onInput=::updateSearchInput,
                        filtersExpanded=filters,onFilters={filters=it},
                        onSearch={searchTranscripts(it)},
                        onCancel={if(archiveNavigationRunning)operation?.cancel()},onOpen=::openSearchHit)
                } else {
                    ArchiveRecordingsPanel(listModifier,this@Content,rows,busy,
                        canBatch=!asrQueueUnavailable&&pendingQueue==null,confirmBatch=confirmBatch,
                        onRequestBatch={confirmBatch=it},onConfirmBatch={ids->confirmBatch=null;runBatch(ids)},
                        onDismissBatch={confirmBatch=null},onPlay={openPlayback(it)},onTranscript=::loadTranscript,
                        labels=recordingLabelIndex,labelsFailed=recordingLabelIndexFailed,onLoadLabels=::loadRecordingLabels,
                        onEditLabel=::openRecordingLabel)
                }
            }
        }
    }
}
