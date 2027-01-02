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
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.SoundChannel
import com.dpsmpx.dpcall.archive.platform.FilteredPlayback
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

/** Non-exported screen. Every new foreground visit requires authentication.
 * No sensitive UI state is saved or exposed in recents; no plaintext audio on disk.
 * Single process writer mutex covers canceled IO and activity recreation. */
class ArchiveActivity : ComponentActivity() {
    internal lateinit var vault: ArchiveKeyVault
    internal lateinit var settings: ArchiveSettings
    internal var archive: AuthorizedArchive? = null
    private var session: ArchiveSessionPolicy? = null
    internal var operation: Job? = null
    internal var soundComparison by mutableStateOf<ArchiveSoundComparison?>(null)
    internal var player: MediaPlayer? = null
    internal var mediaSource: ArchiveMediaSource? = null
    internal var focus: AudioFocusRequest? = null
    internal val audioManager by lazy { getSystemService(AudioManager::class.java) }
    internal var originalSpeed = 1f
    internal var playbackSound by mutableStateOf(SoundChannel(NoiseLevel.OFF))
    internal var filteredPlayback: FilteredPlayback? = null
    internal val playbackMutex = Mutex()
    internal var playingRecord by mutableStateOf<ArchiveRecording?>(null)
    internal var ready by mutableStateOf(false)
    internal var playing by mutableStateOf(false)
    internal var followingWords = false
    internal var positionMs by mutableIntStateOf(0)
    internal var durationMs by mutableIntStateOf(0)
    internal var speed by mutableFloatStateOf(1f)
    internal var playbackRepeat by mutableStateOf<PlaybackRepeat?>(null)
    internal var playbackSilence by mutableStateOf<SilenceMap?>(null)
    internal var playbackSkipSilence by mutableStateOf(false)
    internal var playbackSilenceFailed by mutableStateOf(false)
    internal var playbackSilenceTarget:SilenceSeek?=null
    internal var recordingLabelTarget by mutableStateOf<ArchiveRecording?>(null)
    internal var recordingLabelValue by mutableStateOf<RecordingLabel?>(null)
    internal var recordingLabelLoaded by mutableStateOf(false)
    internal var recordingLabelFailed by mutableStateOf(false)
    internal var recordingLabelSuggestion by mutableStateOf<RecordingLabelSuggestionReport?>(null)
    internal var recordingLabelSuggestionFinished by mutableStateOf(false)
    internal var recordingLabelSuggestionFailed by mutableStateOf(false)
    internal var recordingLabelIndex by mutableStateOf<List<RecordingLabel>?>(null)
    internal var recordingLabelIndexFailed by mutableStateOf(false)
    internal var audioNavigationOpen by mutableStateOf(false)
    internal var audioNavigationRunning by mutableStateOf(false)
    internal var audioBookmarks by mutableStateOf<List<AudioBookmark>?>(null)
    internal var audioNavigationFailed by mutableStateOf(false)
    internal var audioNavigationJob:Job?=null
    internal var audioNavigationEpoch=0L
    internal var playbackSeeking by mutableStateOf(false)
    internal var playbackSeekIssued=0L
    internal var playbackResumeAfterSeek=false
    internal var generation = 0L
    internal var started = false
    internal var awaitingCredential = false
    private var deviceConfirmed = false
    private var pendingMode: ArchiveKeyVault.Mode? = null
    internal var unlocked by mutableStateOf(false)
    internal var busy by mutableStateOf(false)
    internal var importing by mutableStateOf(false)
    internal var passwordMode by mutableStateOf(false)
    internal var createPassword by mutableStateOf(false)
    internal var status by mutableStateOf<Int?>(null)
    internal var backupSelection by mutableStateOf<BackupSelection?>(null)
    internal var backupPicker:BackupAction?=null
    internal data class TextExportRequest(val id:UUID,val format:TranscriptExportFormat,val root:String,val issued:Long,
        val analysis:AnalysisExportPlan?=null,val range:RangeExportPlan?=null)
    internal data class TextExportSelection(val request:TextExportRequest,val uri:Uri)
    internal var textExportPicker:TextExportRequest?=null
    internal var textExportSelection by mutableStateOf<TextExportSelection?>(null)
    internal var textExportRunning=false
    internal var evidenceReview by mutableStateOf<TaskEvidenceReview?>(null)
    internal var conversationNotes by mutableStateOf<ConversationNotes?>(null)
    internal var notesTemplateOpen by mutableStateOf(false)
    internal var savedAnalysisTemplates by mutableStateOf<List<SavedAnalysisTemplate>?>(null)
    internal var savedAnalysisTemplatesFailed by mutableStateOf(false)
    internal var notesSourceChanged by mutableStateOf(false)
    internal var analysisRunning by mutableStateOf(false)
    internal var contactContextOpen by mutableStateOf(false)
    internal var contactContextReport by mutableStateOf<ContactContextReport?>(null)
    internal var contactContextFailed by mutableStateOf(false)
    internal var contactQuestionOpen by mutableStateOf(false)
    internal var contactQuestionReport by mutableStateOf<ContactQuestionReport?>(null)
    internal var contactQuestionFailed by mutableStateOf(false)
    internal var contactQuestionSourceChanged by mutableStateOf(false)
    internal var privateNotesOpen by mutableStateOf(false)
    internal var privateNotesRows by mutableStateOf<List<PrivateContactNote>?>(null)
    internal var privateNotesFailed by mutableStateOf(false)
    internal var localReply by mutableStateOf<LocalReply?>(null)
    internal var questionOpen by mutableStateOf(false)
    internal var questionReport by mutableStateOf<QuestionReport?>(null)
    internal var questionFailed by mutableStateOf(false)
    internal var archiveQuestionOpen by mutableStateOf(false)
    internal var archiveQuestionReport by mutableStateOf<ArchiveQuestionReport?>(null)
    internal var archiveQuestionFailed by mutableStateOf(false)
    internal var relatedOpen by mutableStateOf(false)
    internal var relatedReport by mutableStateOf<RelatedConversationReport?>(null)
    internal var relatedFailed by mutableStateOf(false)
    internal var comparisonOpen by mutableStateOf(false)
    internal var comparisonReport by mutableStateOf<ConversationComparison?>(null)
    internal var comparisonFailed by mutableStateOf(false)
    internal var backupRunning by mutableStateOf(false)
    internal var backupProgress by mutableStateOf(0L)
    internal var backupVerifying by mutableStateOf(false)
    internal var backupReport by mutableStateOf<ArchiveBackupReport?>(null)
    internal var backupDeepVerified by mutableStateOf(false)
    internal var generationInventory by mutableStateOf<ArchiveGenerationInventory?>(null)
    internal var generationTarget by mutableStateOf<ArchiveGeneration?>(null)
    internal var emergencyPlan by mutableStateOf<ArchiveRecoveryInventory?>(null)
    internal var recoveryAwaiting=false
    internal var recoveryPermit:java.util.concurrent.atomic.AtomicBoolean?=null
    internal var recoveryDeadline=0L
    internal var recoveryDeviceConfirmed=false
    internal var rows by mutableStateOf(emptyList<ArchiveRecording>())
    internal var showPendingRecordings by mutableStateOf(false)
    internal var pendingRecordingIds by mutableStateOf(emptyList<UUID>())
    internal var interruptedRecordings by mutableIntStateOf(0)
    internal var pendingStorage by mutableStateOf<PendingStorage?>(null)
    internal var recoveryResult by mutableStateOf<PendingRecovery?>(null)
    internal var showSystemHistory by mutableStateOf(false)
    internal var unifiedHistory by mutableStateOf(false)
    internal var requestedHistoryScope by mutableStateOf<HistoryContactScope?>(null)
    internal var activeHistoryScope by mutableStateOf<HistoryContactScope?>(null)
    private var pendingHistoryLaunch:HistoryLaunchRequest?=null
    internal var activeHistorySource by mutableStateOf(HistorySource.ALL)
    internal var peerHistory by mutableStateOf(emptyList<PeerHistoryEntry>())
    internal var peerHistoryUnavailable by mutableStateOf(false)
    internal var protectedPeerRows by mutableStateOf(emptyList<PeerHistoryEntry>())
    internal var recentPeerRows by mutableStateOf<List<PeerHistoryEntry>?>(null)
    internal var peerArchivedCount by mutableIntStateOf(0)
    internal var autoArchivePeers by mutableStateOf(false)
    internal var peerSaveFailed by mutableStateOf(false)
    internal var systemHistory by mutableStateOf(emptyList<SystemCallEntry>())
    internal var historyPreview by mutableStateOf<SystemCallLogScan?>(null)
    internal var historySourceOperation=false
    internal var historyAdded by mutableStateOf<Int?>(null)
    internal var historyLinkTarget by mutableStateOf<SystemCallEntry?>(null)
    internal var historyLinks by mutableStateOf(emptyList<CallRecordingAssociation>())
    internal var historyLinkCandidates by mutableStateOf(emptyList<ArchiveRecording>())
    internal var historyDirectory by mutableStateOf(SystemHistoryDirectory())
    internal var historyLinkCounts by mutableStateOf(emptyMap<SystemCallKey,Int>())
    internal var historyContactsUnavailable by mutableStateOf(false)
    internal var storageUsage by mutableStateOf<ArchiveStorageUsage?>(null)
    internal var storageThresholds by mutableStateOf(ArchiveStorageThresholds())
    internal var storageNotifications by mutableStateOf(false)
    internal var storageDialog by mutableStateOf(false)
    internal var storageAlertSent=false
    internal var pendingImportInfo by mutableStateOf<PcmJournalInfo?>(null)
    internal var pendingImportResult by mutableStateOf<Int?>(null)
    internal var preview by mutableStateOf<List<AudioSource>?>(null)
    internal var progress by mutableStateOf<BatchProgress?>(null)
    internal var timeout by mutableIntStateOf(15)
    internal var hasFolder by mutableStateOf(false)
    internal var autoImportOnUnlock by mutableStateOf(false)
    internal var confirmAutoImport by mutableStateOf(false)
    internal var scanning by mutableStateOf(false)
    internal var selectedTranscript by mutableStateOf<Pair<ArchiveRecording,LocalTranscript?>?>(null)
    internal var searchMode by mutableStateOf(false)
    internal var searchInput by mutableStateOf(ArchiveSearchInput())
    internal var searchPosition by mutableStateOf(ArchiveSearchPosition())
    internal var taskReturn by mutableStateOf(false)
    internal var searchReturn by mutableStateOf(false)
    internal var transcriptAnchor by mutableStateOf<Int?>(null)
    internal var archiveNavigationRunning=false
    // Keep hits, verified labels and coverage together, and discard them together on lock.
    internal var searchReport by mutableStateOf<TranscriptSearchReport?>(null)
    internal val hits get() = searchReport?.hits.orEmpty()
    internal val searched get() = searchReport != null
    internal var catalogFailures by mutableIntStateOf(0)
    internal var transcribing by mutableStateOf(false)
    internal var asrSegments by mutableIntStateOf(0)
    internal var signalQuality by mutableStateOf<Pair<UUID,PcmSignalQuality>?>(null)
    internal var asrPerformance by mutableStateOf<AsrRunReport?>(null)
    internal data class AsrRunReport(val id:UUID,val performance:AsrPerformance,val setupNanos:Long,val diarized:Boolean,val noise:NoiseLevel=NoiseLevel.OFF)
    internal var pendingQueue by mutableStateOf<PendingAsrQueue?>(null)
    internal var finishedQueue by mutableStateOf<PendingAsrQueue?>(null)
    internal var autoAsr by mutableStateOf(AutoAsrPolicy())
    internal val asrReminder by lazy{AsrScheduleReminder(this)}
    internal var asrReminderEnabled by mutableStateOf(false)
    internal var confirmBackgroundAsr by mutableStateOf<PendingAsrQueue?>(null)
    internal var autoAttempted=false
    internal var autoRunning=false
    internal var resumed=false
    internal var showAutoSettings by mutableStateOf(false)
    internal var autoPowerBlock by mutableStateOf<AutoAsrPolicy.PowerBlock?>(null)
    internal var autoPaused by mutableStateOf(false)
    internal var autoQueueWarning by mutableStateOf(false)
    internal var asrQueueUnavailable by mutableStateOf(false)
    internal var asrDiagnostic by mutableStateOf<ArchiveAsrDiagnostic?>(null)
    internal var showAsrDiagnostic by mutableStateOf(false)
    internal var confirmQuarantine by mutableStateOf(false)
    internal var diagnosticProgress by mutableIntStateOf(0)
    internal var confirmSkip by mutableStateOf<PendingAsrQueue?>(null)
    internal var confirmBatch by mutableStateOf<List<java.util.UUID>?>(null)
    internal var confirmClear by mutableStateOf(false)
    internal val reminders by lazy { PrivateReminderScheduler(this) }
    internal var remindersEnabled by mutableStateOf(false)
    internal var confirmReminders by mutableStateOf(false)
    internal var taskMode by mutableStateOf(false)
    internal var taskLedger by mutableStateOf(PrivateTaskLedger())
    internal var taskProposal by mutableStateOf<TaskProposal?>(null)
    internal var speakerEdit by mutableStateOf<Pair<Int,TranscriptSegment>?>(null)
    internal var textEdit by mutableStateOf<Pair<Int,TranscriptSegment>?>(null)
    internal var transcriptReview by mutableStateOf<TranscriptReview?>(null)
    internal var previousTranscriptFor by mutableStateOf<UUID?>(null)
    internal var speakerAvailable by mutableStateOf(false)
    internal var confirmDiarization by mutableStateOf(false)
    internal var suggestionBatch by mutableStateOf<TaskSuggestionBatch?>(null)
    internal var suggestionRecord by mutableStateOf<UUID?>(null)
    internal var privateEditor by mutableStateOf<PrivateEditorRequest?>(null)
    internal var removeTaskId by mutableStateOf<String?>(null)

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            awaitingCredential = false
            pendingMode = null
            backupPicker=null
            textExportPicker=null
            recoveryAwaiting=false
            lock()
        }
    }

    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(!callsPermitArchive()){lock();finish();return@registerForActivityResult}
        val mode = pendingMode
        val expected = awaitingCredential
        pendingMode = null
        awaitingCredential = false
        if (!expected || result.resultCode != Activity.RESULT_OK || mode == null) {
            pendingHistoryLaunch=null
            requestedHistoryScope=null
            textExportSelection=null
            status = R.string.archive_auth_error
            return@registerForActivityResult
        }
        deviceConfirmed = true
        if (mode == ArchiveKeyVault.Mode.PASSWORD) {
            passwordMode = true
            createPassword = false
        } else {
            open(mode, null)
        }
    }

    internal val recoveryCredential=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val expected=recoveryAwaiting
        recoveryAwaiting=false
        if(expected&&result.resultCode==Activity.RESULT_OK&&callsPermitArchive()&&!BackgroundAsrCoordinator.active.value){
            issueRecoveryPermit(true)
            if(resumed)loadEmergencyInventory()
        }else{lock();status=R.string.archive_auth_error}
    }
    internal val textPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){acceptTextExport(TranscriptExportFormat.TXT,it)}
    internal val markdownPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")){acceptTextExport(TranscriptExportFormat.MARKDOWN,it)}
    internal val jsonPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){acceptTextExport(TranscriptExportFormat.JSON,it)}
    internal val srtPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")){acceptTextExport(TranscriptExportFormat.SRT,it)}
    internal val vttPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/vtt")){acceptTextExport(TranscriptExportFormat.VTT,it)}
    internal val wavPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")){acceptTextExport(TranscriptExportFormat.WAV,it)}
    internal val backupExportPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        acceptBackupSelection(BackupAction.EXPORT,uri)
    }
    internal val backupVerifyPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        acceptBackupSelection(BackupAction.VERIFY,uri)
    }
    internal val backupRestorePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        acceptBackupSelection(BackupAction.RESTORE,uri)
    }
    internal val historyPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        lock()
        status=if(granted)R.string.system_history_reauth else R.string.system_history_denied
    }

    internal val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val uri = data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            try {
                XiaomiCallSource(contentResolver).persistReadGrant(uri, data.flags)
                val old = settings.folder
                settings.folder = uri
                if (old != null && old != uri) runCatching {
                    contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                hasFolder = true
                autoImportOnUnlock=settings.autoImportOnUnlock
                // Picker is another activity, so the prior authorization is revoked.
                lock()
                status = R.string.archive_reauth_folder
            } catch (_: Exception) { status = R.string.archive_io_error }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingHistoryLaunch=HistoryNavigation.consume(intent)
        requestedHistoryScope=pendingHistoryLaunch?.scope
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        vault = ArchiveKeyVault(this)
        settings = ArchiveSettings(this)
        autoArchivePeers=settings.autoArchivePeerHistory
        timeout = settings.timeoutMinutes
        autoAsr=settings.autoAsr
        asrReminderEnabled=asrReminder.enabled()
        storageThresholds=settings.storageThresholds
        storageNotifications=settings.storageNotifications
        hasFolder = settings.folder != null
        autoImportOnUnlock=settings.autoImportOnUnlock
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent { DPCallTheme { Content() } }
        lifecycleScope.launch {
            while (isActive) {
                val follow = resumed && playing && followingWords
                delay(if (playbackRepeat != null || playbackSeeking || follow) 100L else if (playing) 250L else 500L)
                if (unlocked && archive?.isAuthorized() != true) lock()
                if(recoveryPermit!=null&&SystemClock.elapsedRealtime()>=recoveryDeadline)lock()
                if(ready)pollPlayback()
            }
        }
        lifecycleScope.launch{
            while(isActive){delay(15_000);checkAutoAsr()}
        }
        lifecycleScope.launch{
            BackgroundAsrCoordinator.active.collect{running->
                if(running&&unlocked)lock()
            }
        }
        lifecycleScope.launch {
            CallManager.uiState.collect { if (it.state.isActive) { lock(); finish() } }
        }
        lifecycleScope.launch {
            ManagedCallUiBridge.state.collect { if(it.owner!=null){lock();finish()} }
        }
    }

    override fun onStart() { super.onStart(); started = true }
    override fun onResume(){
        super.onResume();resumed=true
        asrReminderEnabled=asrReminder.enabled()
        // Clear generic notification when opening the archive, never unlock it.
        runCatching{asrReminder.dismissNotification()}
        if(recoveryPermit!=null&&emergencyPlan==null&&!busy)loadEmergencyInventory()
        else openRequestedHistory()
    }

    /** Consume navigation only after the normal archive session is authenticated and foreground. */
    private fun openRequestedHistory():Boolean{
        val request=pendingHistoryLaunch?:return false
        if(!request.canOpen(unlocked,archive?.isAuthorized()==true,resumed,busy,callsPermitArchive()))return true
        pendingHistoryLaunch=null
        openSystemHistory(request.source)
        return true
    }

    override fun onPause(){
        resumed=false
        closeSoundComparison()
        clearAudioNavigation()
        clearRecordingLabelState()
        clearPlaybackSilence()
        if(filteredPlayback!=null||playbackRepeat!=null||playbackResumeAfterSeek)cancelPlaybackRepeat(pause=true)
        if(autoRunning){autoPaused=true;operation?.cancel()}
        if(backupRunning||textExportRunning||analysisRunning)operation?.cancel()
        if(historySourceOperation||archiveNavigationRunning)operation?.cancel()
        clearTranscriptNavigation()
        evidenceReview=null
        historyPreview=null
        conversationNotes=null
        clearQuestion()
        if(recoveryPermit!=null)lock()
        super.onPause()
    }
    override fun onStop() {
        started = false
        // Do not preserve decrypted data when leaving for system credential/picker.
        // Keep only a pending credential result, never a successful token.
        lock(keepBackupSelection=awaitingCredential)
        super.onStop()
    }

    override fun onDestroy() {
        awaitingCredential = false
        pendingMode = null
        backupPicker=null
        textExportPicker=null
        recoveryAwaiting=false
        lock()
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        session?.touch()
    }

    internal fun lock(keepBackupSelection:Boolean=false) {
        generation++
        clearRecordingLabelState()
        if(!keepBackupSelection){requestedHistoryScope=null;pendingHistoryLaunch=null}
        activeHistoryScope=null
        activeHistorySource=HistorySource.ALL
        if(!keepBackupSelection){backupSelection=null;textExportSelection=null}
        textExportRunning=false
        evidenceReview=null
        conversationNotes=null;analysisRunning=false
        clearQuestion()
        backupRunning=false
        backupProgress=0L
        backupVerifying=false
        backupReport=null
        backupDeepVerified=false
        generationInventory=null
        generationTarget=null
        emergencyPlan=null
        recoveryPermit?.set(false)
        recoveryPermit=null
        recoveryDeadline=0L
        recoveryDeviceConfirmed=false
        archive?.revoke()
        closePlayer()
        archive = null
        session = null
        operation?.cancel()
        operation = null
        archiveNavigationRunning=false
        rows = emptyList()
        catalogFailures=0
        showPendingRecordings = false
        pendingRecordingIds = emptyList()
        interruptedRecordings = 0
        pendingStorage = null
        storageUsage = null
        storageDialog = false
        storageAlertSent = false
        recoveryResult = null
        showSystemHistory = false
        unifiedHistory=false
        peerHistory=emptyList()
        peerHistoryUnavailable=false
        protectedPeerRows=emptyList()
        recentPeerRows=null
        peerArchivedCount=0
        peerSaveFailed=false
        systemHistory = emptyList()
        historyPreview = null
        historySourceOperation=false
        historyAdded = null
        historyLinkTarget = null
        historyLinks = emptyList()
        historyLinkCandidates = emptyList()
        historyDirectory = SystemHistoryDirectory()
        historyLinkCounts = emptyMap()
        historyContactsUnavailable = false
        pendingImportInfo = null
        pendingImportResult = null
        selectedTranscript = null
        searchMode = false
        clearTranscriptNavigation()
        transcribing = false
        asrSegments = 0
        signalQuality = null
        asrPerformance = null
        pendingQueue = null
        finishedQueue = null
        autoAttempted=false
        autoRunning=false
        showAutoSettings=false
        confirmBackgroundAsr=null
        autoPowerBlock=null
        autoPaused=false
        autoQueueWarning=false
        asrQueueUnavailable=false
        asrDiagnostic=null
        showAsrDiagnostic=false
        confirmQuarantine=false
        diagnosticProgress=0
        confirmSkip = null
        taskMode = false
        confirmReminders = false
        taskLedger = PrivateTaskLedger()
        taskProposal = null
        speakerEdit = null
        textEdit=null
        transcriptReview = null
        previousTranscriptFor = null
        speakerAvailable = false
        confirmDiarization = false
        suggestionBatch = null
        suggestionRecord = null
        privateEditor = null
        removeTaskId = null
        confirmBatch = null
        confirmClear = false
        preview = null
        progress = null
        status = null
        unlocked = false
        busy = false
        importing = false
        scanning=false
        confirmAutoImport=false
        passwordMode = false
        createPassword = false
        deviceConfirmed = false
    }

    internal fun callsPermitArchive():Boolean=CallCoexistencePolicy.allowArchive(
        CallManager.uiState.value.state.isActive,ManagedCallUiBridge.occupiesCallSession())
    internal fun beginUnlock() {
        if(!callsPermitArchive()){lock();finish();return}
        if (busy || awaitingCredential || recoveryAwaiting || recoveryPermit!=null || !started || BackgroundAsrCoordinator.active.value) return
        status = null
        try {
            vault=ArchiveKeyVault(this)
            val mode = vault.mode()
            if (vault.deviceIsSecure()) {
                pendingMode = mode
                val intent = vault.confirmationIntent(getString(R.string.archive_unlock))
                    ?: throw SecurityException("No device confirmation")
                awaitingCredential = true
                credential.launch(intent)
            } else if (mode == ArchiveKeyVault.Mode.DEVICE) {
                status = R.string.archive_auth_error
            } else {
                passwordMode = true
                createPassword = mode == ArchiveKeyVault.Mode.NOT_INITIALIZED
            }
        } catch (_: Exception) {
            awaitingCredential = false
            pendingMode = null
            status = R.string.archive_auth_error
        }
    }

    internal fun submitPassword(value: String) {
        if(!callsPermitArchive()){lock();finish();return}
        if (busy || value.length !in 8..256) return
        if (vault.deviceIsSecure() && !deviceConfirmed) { lock(); return }
        if (!settings.passwordAllowed()) { status = R.string.archive_password_wait; return }
        settings.passwordAttempt()
        val mode = if (createPassword) ArchiveKeyVault.Mode.NOT_INITIALIZED else ArchiveKeyVault.Mode.PASSWORD
        open(mode, value.toCharArray())
    }

    private fun open(mode: ArchiveKeyVault.Mode, password: CharArray?) {
        if(!callsPermitArchive()){password?.fill('\u0000');lock();finish();return}
        if (busy || BackgroundAsrCoordinator.active.value) { password?.fill('\u0000'); return }
        val stamp = generation
        val policy = ArchiveSessionPolicy(SystemClock::elapsedRealtime, timeout * 60_000L)
        val credentialConfirmed = deviceConfirmed
        val selectedVault=vault
        val asrPolicy=autoAsr
        busy = true
        status = null
        operation = lifecycleScope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    WRITER.withLock {
                        try {
                            check(selectedVault.isCurrent())
                            if (selectedVault.deviceIsSecure() && !credentialConfirmed) throw SecurityException("Device locked")
                            val key = when (mode) {
                                ArchiveKeyVault.Mode.NOT_INITIALIZED -> if (password == null) selectedVault.initializeDevice() else selectedVault.initializePassword(password)
                                ArchiveKeyVault.Mode.DEVICE -> selectedVault.openDevice()
                                ArchiveKeyVault.Mode.PASSWORD -> selectedVault.openPassword(requireNotNull(password))
                            }
                            if (password != null) settings.passwordSuccess()
                            val store = EncryptedArchiveStore(selectedVault.archiveRoot.toPath(), key)
                            store.discardInterruptedImports()
                            policy.authenticated()
                            val opened = AuthorizedArchive(store, policy)
                            val records=opened.inspectCatalog()
                            val recovered=if(records.metadataFailures==0)opened.inspectImportAsr(asrPolicy,VoskModelRepository.SMALL_RU.sha256)
                                else AsrRecoveryState.Unavailable
                            Triple(opened,records,recovered)
                        } finally { password?.fill('\u0000') }
                    }
                }
                if (stamp == generation && started && !isFinishing && callsPermitArchive() && !BackgroundAsrCoordinator.active.value) {
                    session = policy
                    archive = pair.first
                    rows = pair.second.records
                    catalogFailures=pair.second.metadataFailures
                    applyAsrRecovery(pair.third)
                    unlocked = true
                    passwordMode = false
                } else pair.first.revoke()
            } catch (e: CancellationException) { policy.revoke(); throw e }
            catch (_: Exception) { policy.revoke(); if (stamp == generation) status = R.string.archive_auth_error }
            finally {
                password?.fill('\u0000')
                if (stamp == generation) {
                    busy = false
                    if(unlocked&&openRequestedHistory()){
                        // Explicit history navigation takes precedence over unrelated automatic scans.
                    }else if(unlocked&&backupSelection==null&&textExportSelection==null&&catalogFailures==0&&autoImportOnUnlock&&hasFolder&&resumed)scan(automatic=true)
                    else if(unlocked&&backupSelection==null&&textExportSelection==null&&storageNotifications)refreshStorage(false)
                }
            }
        }
    }

    companion object { internal val WRITER = Mutex() }
}
