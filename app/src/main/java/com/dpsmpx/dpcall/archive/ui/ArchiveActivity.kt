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
import java.text.DateFormat
import java.util.Date

/** Non-exported screen. Every new foreground visit requires authentication.
 * No sensitive UI state is saved or exposed in recents; no plaintext audio on disk.
 * Single process writer mutex covers canceled IO and activity recreation. */
class ArchiveActivity : ComponentActivity() {
    private lateinit var vault: ArchiveKeyVault
    private lateinit var settings: ArchiveSettings
    private var archive: AuthorizedArchive? = null
    private var session: ArchiveSessionPolicy? = null
    private var operation: Job? = null
    private var player: MediaPlayer? = null
    private var mediaSource: ArchiveMediaSource? = null
    private var focus: AudioFocusRequest? = null
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private var playingRecord by mutableStateOf<ArchiveRecording?>(null)
    private var ready by mutableStateOf(false)
    private var playing by mutableStateOf(false)
    private var positionMs by mutableIntStateOf(0)
    private var durationMs by mutableIntStateOf(0)
    private var speed by mutableFloatStateOf(1f)
    private var generation = 0L
    private var started = false
    private var awaitingCredential = false
    private var deviceConfirmed = false
    private var pendingMode: ArchiveKeyVault.Mode? = null
    private var unlocked by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var importing by mutableStateOf(false)
    private var passwordMode by mutableStateOf(false)
    private var createPassword by mutableStateOf(false)
    private var status by mutableStateOf<Int?>(null)
    private enum class BackupAction{EXPORT,VERIFY,RESTORE}
    private data class BackupSelection(val uri:Uri,val action:BackupAction)
    private var backupSelection by mutableStateOf<BackupSelection?>(null)
    private var backupPicker:BackupAction?=null
    private data class TextExportRequest(val id:UUID,val format:TranscriptExportFormat,val root:String,val issued:Long)
    private data class TextExportSelection(val request:TextExportRequest,val uri:Uri)
    private var textExportPicker:TextExportRequest?=null
    private var textExportSelection by mutableStateOf<TextExportSelection?>(null)
    private var textExportRunning=false
    private var evidenceReview by mutableStateOf<TaskEvidenceReview?>(null)
    private var conversationNotes by mutableStateOf<ConversationNotes?>(null)
    private var analysisRunning by mutableStateOf(false)
    private var questionOpen by mutableStateOf(false)
    private var questionReport by mutableStateOf<QuestionReport?>(null)
    private var questionFailed by mutableStateOf(false)
    private var archiveQuestionOpen by mutableStateOf(false)
    private var archiveQuestionReport by mutableStateOf<ArchiveQuestionReport?>(null)
    private var archiveQuestionFailed by mutableStateOf(false)
    private var relatedOpen by mutableStateOf(false)
    private var relatedReport by mutableStateOf<RelatedConversationReport?>(null)
    private var relatedFailed by mutableStateOf(false)
    private var backupRunning by mutableStateOf(false)
    private var backupProgress by mutableStateOf(0L)
    private var backupVerifying by mutableStateOf(false)
    private var backupReport by mutableStateOf<ArchiveBackupReport?>(null)
    private var backupDeepVerified by mutableStateOf(false)
    private var generationInventory by mutableStateOf<ArchiveGenerationInventory?>(null)
    private var generationTarget by mutableStateOf<ArchiveGeneration?>(null)
    private var emergencyPlan by mutableStateOf<ArchiveRecoveryInventory?>(null)
    private var recoveryAwaiting=false
    private var recoveryPermit:java.util.concurrent.atomic.AtomicBoolean?=null
    private var recoveryDeadline=0L
    private var recoveryDeviceConfirmed=false
    private var rows by mutableStateOf(emptyList<ArchiveRecording>())
    private var showPendingRecordings by mutableStateOf(false)
    private var pendingRecordingIds by mutableStateOf(emptyList<UUID>())
    private var interruptedRecordings by mutableIntStateOf(0)
    private var pendingStorage by mutableStateOf<PendingStorage?>(null)
    private var recoveryResult by mutableStateOf<PendingRecovery?>(null)
    private var showSystemHistory by mutableStateOf(false)
    private var unifiedHistory by mutableStateOf(false)
    private var requestedHistoryScope by mutableStateOf<HistoryContactScope?>(null)
    private var activeHistoryScope by mutableStateOf<HistoryContactScope?>(null)
    private var peerHistory by mutableStateOf(emptyList<PeerHistoryEntry>())
    private var peerHistoryUnavailable by mutableStateOf(false)
    private var protectedPeerRows by mutableStateOf(emptyList<PeerHistoryEntry>())
    private var recentPeerRows by mutableStateOf<List<PeerHistoryEntry>?>(null)
    private var peerArchivedCount by mutableIntStateOf(0)
    private var autoArchivePeers by mutableStateOf(false)
    private var peerSaveFailed by mutableStateOf(false)
    private var systemHistory by mutableStateOf(emptyList<SystemCallEntry>())
    private var historyPreview by mutableStateOf<SystemCallLogScan?>(null)
    private var historyAdded by mutableStateOf<Int?>(null)
    private var historyLinkTarget by mutableStateOf<SystemCallEntry?>(null)
    private var historyLinks by mutableStateOf(emptyList<CallRecordingAssociation>())
    private var historyLinkCandidates by mutableStateOf(emptyList<ArchiveRecording>())
    private var historyDirectory by mutableStateOf(SystemHistoryDirectory())
    private var historyLinkCounts by mutableStateOf(emptyMap<SystemCallKey,Int>())
    private var historyContactsUnavailable by mutableStateOf(false)
    private var storageUsage by mutableStateOf<ArchiveStorageUsage?>(null)
    private var storageThresholds by mutableStateOf(ArchiveStorageThresholds())
    private var storageNotifications by mutableStateOf(false)
    private var storageDialog by mutableStateOf(false)
    private var storageAlertSent=false
    private var pendingImportInfo by mutableStateOf<PcmJournalInfo?>(null)
    private var pendingImportResult by mutableStateOf<Int?>(null)
    private var preview by mutableStateOf<List<AudioSource>?>(null)
    private var progress by mutableStateOf<BatchProgress?>(null)
    private var timeout by mutableIntStateOf(15)
    private var hasFolder by mutableStateOf(false)
    private var autoImportOnUnlock by mutableStateOf(false)
    private var confirmAutoImport by mutableStateOf(false)
    private var scanning by mutableStateOf(false)
    private var selectedTranscript by mutableStateOf<Pair<ArchiveRecording,LocalTranscript?>?>(null)
    private var searchMode by mutableStateOf(false)
    private var hits by mutableStateOf(emptyList<TranscriptHit>())
    private var searched by mutableStateOf(false)
    private var catalogFailures by mutableIntStateOf(0)
    private var searchTranscriptFailures by mutableIntStateOf(0)
    private var searchMetadataFailures by mutableIntStateOf(0)
    private var transcribing by mutableStateOf(false)
    private var asrSegments by mutableIntStateOf(0)
    private var signalQuality by mutableStateOf<Pair<UUID,PcmSignalQuality>?>(null)
    private var asrPerformance by mutableStateOf<AsrRunReport?>(null)
    private data class AsrRunReport(val id:UUID,val performance:AsrPerformance,val setupNanos:Long,val diarized:Boolean)
    private var pendingQueue by mutableStateOf<PendingAsrQueue?>(null)
    private var finishedQueue by mutableStateOf<PendingAsrQueue?>(null)
    private var autoAsr by mutableStateOf(AutoAsrPolicy())
    private val asrReminder by lazy{AsrScheduleReminder(this)}
    private var asrReminderEnabled by mutableStateOf(false)
    private var confirmBackgroundAsr by mutableStateOf<PendingAsrQueue?>(null)
    private var autoAttempted=false
    private var autoRunning=false
    private var resumed=false
    private var showAutoSettings by mutableStateOf(false)
    private var autoPowerBlock by mutableStateOf<AutoAsrPolicy.PowerBlock?>(null)
    private var autoPaused by mutableStateOf(false)
    private var autoQueueWarning by mutableStateOf(false)
    private var asrQueueUnavailable by mutableStateOf(false)
    private var asrDiagnostic by mutableStateOf<ArchiveAsrDiagnostic?>(null)
    private var showAsrDiagnostic by mutableStateOf(false)
    private var confirmQuarantine by mutableStateOf(false)
    private var diagnosticProgress by mutableIntStateOf(0)
    private var confirmSkip by mutableStateOf<PendingAsrQueue?>(null)
    private var confirmBatch by mutableStateOf<List<java.util.UUID>?>(null)
    private var confirmClear by mutableStateOf(false)
    private val reminders by lazy { PrivateReminderScheduler(this) }
    private var remindersEnabled by mutableStateOf(false)
    private var confirmReminders by mutableStateOf(false)
    private var taskMode by mutableStateOf(false)
    private var taskLedger by mutableStateOf(PrivateTaskLedger())
    private var taskProposal by mutableStateOf<TaskProposal?>(null)
    private var speakerEdit by mutableStateOf<Pair<Int,TranscriptSegment>?>(null)
    private var textEdit by mutableStateOf<Pair<Int,TranscriptSegment>?>(null)
    private var confirmRetranscribe by mutableStateOf(false)
    private var speakerAvailable by mutableStateOf(false)
    private var confirmDiarization by mutableStateOf(false)
    private var suggestionBatch by mutableStateOf<TaskSuggestionBatch?>(null)
    private var suggestionRecord by mutableStateOf<UUID?>(null)
    private var privateEditor by mutableStateOf<PrivateEditorRequest?>(null)
    private var removeTaskId by mutableStateOf<String?>(null)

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

    private val recoveryCredential=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val expected=recoveryAwaiting
        recoveryAwaiting=false
        if(expected&&result.resultCode==Activity.RESULT_OK&&callsPermitArchive()&&!BackgroundAsrCoordinator.active.value){
            issueRecoveryPermit(true)
            if(resumed)loadEmergencyInventory()
        }else{lock();status=R.string.archive_auth_error}
    }
    private val textPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){acceptTextExport(TranscriptExportFormat.TXT,it)}
    private val markdownPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")){acceptTextExport(TranscriptExportFormat.MARKDOWN,it)}
    private val jsonPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){acceptTextExport(TranscriptExportFormat.JSON,it)}
    private fun acceptTextExport(format:TranscriptExportFormat,uri:Uri?){
        val request=textExportPicker
        textExportPicker=null
        lock()
        if(request!=null&&request.format==format&&uri!=null&&uri.scheme=="content"&&callsPermitArchive()&&
            SystemClock.elapsedRealtime()-request.issued in 0..300_000L){
            textExportSelection=TextExportSelection(request,uri)
        }
    }
    private fun chooseTextExport(record:ArchiveRecording,format:TranscriptExportFormat){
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
    private fun runTextExport(selection:TextExportSelection){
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
                withContext(Dispatchers.IO){WRITER.withLock{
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
    @Composable private fun TextExportControls(){
        val selection=textExportSelection?:return
        if(!unlocked){
            Text(stringResource(R.string.archive_text_export_reauth))
            TextButton(enabled=!busy&&!awaitingCredential,onClick={textExportSelection=null}){Text(stringResource(R.string.archive_cancel))}
        }else if(!busy)AlertDialog(onDismissRequest={textExportSelection=null},
            title={Text(stringResource(R.string.archive_text_export))},
            text={Text(stringResource(R.string.archive_text_export_warning,selection.request.format.extension))},
            confirmButton={TextButton(onClick={runTextExport(selection)}){Text(stringResource(R.string.archive_text_export))}},
            dismissButton={TextButton(onClick={textExportSelection=null}){Text(stringResource(R.string.archive_cancel))}})
    }
    private val backupExportPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        acceptBackupSelection(BackupAction.EXPORT,uri)
    }
    private val backupVerifyPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        acceptBackupSelection(BackupAction.VERIFY,uri)
    }
    private val backupRestorePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        acceptBackupSelection(BackupAction.RESTORE,uri)
    }
    private fun acceptBackupSelection(action:BackupAction,uri:Uri?){
        val expected=backupPicker==action
        backupPicker=null
        lock()
        if(expected&&uri!=null&&uri.scheme=="content"&&callsPermitArchive()){
            backupSelection=BackupSelection(uri,action)
            if(action!=BackupAction.VERIFY)status=R.string.archive_backup_reauth
        }
    }
    private fun chooseBackup(action:BackupAction){
        if(busy||awaitingCredential||recoveryAwaiting||recoveryPermit!=null||backupPicker!=null||!resumed||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
        lock()
        backupPicker=action
        try{
            when(action){
                BackupAction.EXPORT->backupExportPicker.launch("DP_Call_archive.dpb")
                BackupAction.VERIFY->backupVerifyPicker.launch(arrayOf("application/octet-stream","*/*"))
                BackupAction.RESTORE->backupRestorePicker.launch(arrayOf("application/octet-stream","*/*"))
            }
        }catch(_:Exception){backupPicker=null;status=R.string.archive_io_error}
    }

    private val historyPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        lock()
        status=if(granted)R.string.system_history_reauth else R.string.system_history_denied
    }

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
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
        requestedHistoryScope=HistoryNavigation.consume(intent)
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
                delay(500)
                if (unlocked && archive?.isAuthorized() != true) lock()
                if(recoveryPermit!=null&&SystemClock.elapsedRealtime()>=recoveryDeadline)lock()
                if (ready) runCatching { player?.let { positionMs = it.currentPosition; playing = it.isPlaying } }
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
    }
    override fun onPause(){
        resumed=false
        if(autoRunning){autoPaused=true;operation?.cancel()}
        if(backupRunning||textExportRunning||analysisRunning)operation?.cancel()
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

    private fun lock(keepBackupSelection:Boolean=false) {
        generation++
        if(!keepBackupSelection)requestedHistoryScope=null
        activeHistoryScope=null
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
        rows = emptyList()
        catalogFailures=0
        searchTranscriptFailures=0
        searchMetadataFailures=0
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
        hits = emptyList()
        searched = false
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
        confirmRetranscribe=false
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

    private fun callsPermitArchive():Boolean=CallCoexistencePolicy.allowArchive(
        CallManager.uiState.value.state.isActive,ManagedCallUiBridge.occupiesCallSession())
    private fun beginUnlock() {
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

    private fun submitPassword(value: String) {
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
                    if(unlocked&&backupSelection==null&&textExportSelection==null&&catalogFailures==0&&autoImportOnUnlock&&hasFolder&&resumed)scan(automatic=true)
                    else if(unlocked&&backupSelection==null&&textExportSelection==null&&storageNotifications)refreshStorage(false)
                }
            }
        }
    }

    private fun runArchiveBackup(selection:BackupSelection,password:CharArray,deepVerify:Boolean=false,includeRecentPeers:Boolean=false){
        val active=archive
        val exporting=selection.action==BackupAction.EXPORT
        val restoring=selection.action==BackupAction.RESTORE
        val selectedVault=vault
        if(backupSelection!=selection||busy||!resumed||!callsPermitArchive()||BackgroundAsrCoordinator.active.value||
            ((exporting||restoring)&&active?.isAuthorized()!=true)||password.size !in (if(exporting)12 else 8)..256){
            password.fill('\u0000');return
        }
        backupSelection=null
        backupReport=null
        backupDeepVerified=false
        backupRunning=true
        backupVerifying=!exporting
        backupProgress=0L
        busy=true
        status=null
        closePlayer()
        val stamp=generation
        val app=applicationContext
        val switched=java.util.concurrent.atomic.AtomicBoolean(false)
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val report=withContext(Dispatchers.IO){
                    WRITER.withLock{
                        val cancelled={ !job.isActive||!callsPermitArchive()||((exporting||restoring)&&active?.isAuthorized()!=true) }
                        var last=0L
                        var lastUpdate=SystemClock.elapsedRealtime()
                        var phase=!exporting
                        val publish:(Long)->Unit={bytes->
                            val now=SystemClock.elapsedRealtime()
                            if(bytes-last>=1024*1024L&&now-lastUpdate>=250L){
                                last=bytes
                                lastUpdate=now
                                val verifying=phase
                                runOnUiThread{
                                    if(stamp==generation&&backupRunning){
                                        backupProgress=bytes
                                        backupVerifying=verifying
                                    }
                                }
                            }
                        }
                        if(exporting){
                            if(includeRecentPeers){
                                val recent=recentPeerSnapshot()
                                requireNotNull(active).savePeerHistory(recent,cancelled)
                            }
                            ArchiveBackupFiles.exportAndVerify(app,selection.uri,requireNotNull(active),password,cancelled,publish){
                                last=0L;lastUpdate=SystemClock.elapsedRealtime();phase=true
                                runOnUiThread{if(stamp==generation&&backupRunning){backupVerifying=true;backupProgress=0L}}
                            }
                        }else if(restoring){
                            val staged=ArchiveBackupFiles.stage(app,selection.uri,password,selectedVault.restoreParent(),cancelled,publish)
                            val guard={if(cancelled())throw CancellationException("Restore cancelled")}
                            try{
                                guard()
                                resetArchiveAutomation()
                                selectedVault.activateRestored(staged,password,guard)
                                switched.set(true)
                                staged.report
                            }finally{
                                ArchiveGenerationLayout.discardStaging(selectedVault.restoreParent(),staged.directory)
                            }
                        }else if(deepVerify){
                            val parent=selectedVault.restoreParent()
                            val staged=ArchiveBackupFiles.stage(app,selection.uri,password,parent,cancelled,publish)
                            try{
                                ArchiveBackup.validateStaged(staged,password){
                                    if(cancelled())throw CancellationException("Verification cancelled")
                                }
                                staged.report
                            }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
                        }else ArchiveBackupFiles.verify(app,selection.uri,password,cancelled,publish)
                    }
                }
                if(restoring)return@launch
                if(stamp==generation&&(!exporting||active?.isAuthorized()==true)){
                    backupReport=report
                    backupDeepVerified=deepVerify&&!exporting&&!restoring
                    backupProgress=report.ciphertextBytes
                }
            }catch(e:CancellationException){
                if(stamp==generation)status=if(exporting)R.string.archive_backup_unverified else R.string.archive_import_stopped
                throw e
            }catch(_:Exception){
                if(stamp==generation)status=if(exporting)R.string.archive_backup_unverified else if(restoring)R.string.archive_backup_restore_failed else R.string.archive_backup_verify_failed
            }finally{
                password.fill('\u0000')
                if(restoring&&(switched.get()||runCatching{!selectedVault.isCurrent()}.getOrDefault(true))){
                    lock();finish()
                }else if(stamp==generation){
                    backupRunning=false;busy=false
                    if(restoring){autoArchivePeers=settings.autoArchivePeerHistory;autoAsr=settings.autoAsr;autoImportOnUnlock=settings.autoImportOnUnlock;asrReminderEnabled=asrReminder.enabled()}
                }
            }
        }
        operation?.invokeOnCompletion{password.fill('\u0000')}
    }

    private fun resetArchiveAutomation(){
        reminders.invalidate()
        settings.autoImportOnUnlock=false
        settings.autoArchivePeerHistory=false
        settings.autoAsr=AutoAsrPolicy()
        asrReminder.configure(false,settings.autoAsr.hour)
    }
    private fun issueRecoveryPermit(confirmed:Boolean){
        recoveryPermit?.set(false)
        recoveryPermit=java.util.concurrent.atomic.AtomicBoolean(true)
        recoveryDeadline=SystemClock.elapsedRealtime()+15*60_000L
        recoveryDeviceConfirmed=confirmed
    }
    private fun beginEmergencyRecovery(){
        if(unlocked||busy||awaitingCredential||recoveryAwaiting||backupPicker!=null||!resumed||
            !callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
        lock()
        try{
            vault=ArchiveKeyVault(this)
            if(vault.deviceIsSecure()){
                val intent=vault.confirmationIntent(getString(R.string.archive_emergency_recovery))
                    ?:throw SecurityException("Device confirmation unavailable")
                recoveryAwaiting=true
                recoveryCredential.launch(intent)
            }else{
                issueRecoveryPermit(false)
                loadEmergencyInventory()
            }
        }catch(_:Exception){recoveryAwaiting=false;lock();status=R.string.archive_auth_error}
    }
    private fun loadEmergencyInventory(){
        val permit=recoveryPermit?:return
        if(busy||!resumed||unlocked)return
        val deadline=recoveryDeadline
        val confirmed=recoveryDeviceConfirmed
        val selectedVault=vault
        val stamp=generation
        busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
                    selectedVault.recoveryGenerations{
                        if(!job.isActive||!permit.get()||SystemClock.elapsedRealtime()>=deadline||
                            !callsPermitArchive()||!selectedVault.recoveryDeviceAllowed(confirmed))
                            throw CancellationException("Recovery cancelled")
                    }
                }}
                if(stamp==generation&&permit.get()){
                    emergencyPlan=result
                    generationInventory=result.inventory
                }
            }catch(e:CancellationException){if(stamp==generation)lock();throw e}
            catch(_:Exception){if(stamp==generation){lock();status=R.string.archive_backup_restore_failed}}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun recoverSavedGeneration(target:ArchiveGeneration,password:CharArray?){
        val plan=emergencyPlan
        val permit=recoveryPermit
        val confirmed=recoveryDeviceConfirmed
        val deadline=recoveryDeadline
        if(plan==null||permit==null||!permit.get()||busy||unlocked||!resumed||target.active||
            SystemClock.elapsedRealtime()>=deadline||!callsPermitArchive()||BackgroundAsrCoordinator.active.value||
            target !in plan.inventory.generations||(!confirmed&&!target.passwordProtected)||
            (target.passwordProtected&&(password==null||password.size !in 8..256))){
            password?.fill('\u0000');return
        }
        if(target.passwordProtected&&!settings.passwordAllowed()){
            password?.fill('\u0000');status=R.string.archive_password_wait;return
        }
        if(target.passwordProtected)settings.passwordAttempt()
        val selectedVault=vault
        val stamp=generation
        val switched=java.util.concurrent.atomic.AtomicBoolean(false)
        generationTarget=null;generationInventory=null
        busy=true;backupRunning=true;backupVerifying=true;backupProgress=0L
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            var failure=false
            try{
                withContext(Dispatchers.IO){WRITER.withLock{
                    val guard={if(!job.isActive||!permit.get()||SystemClock.elapsedRealtime()>=deadline||
                        !callsPermitArchive()||BackgroundAsrCoordinator.active.value)throw CancellationException("Recovery cancelled")}
                    selectedVault.recoverGeneration(target.id,plan,password,confirmed,guard,::resetArchiveAutomation)
                    switched.set(true)
                    if(target.passwordProtected)settings.passwordSuccess()
                }}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=true}
            finally{
                password?.fill('\u0000')
                if(switched.get()){lock();finish()}
                else if(stamp==generation){
                    lock()
                    autoArchivePeers=settings.autoArchivePeerHistory;autoAsr=settings.autoAsr;autoImportOnUnlock=settings.autoImportOnUnlock;asrReminderEnabled=asrReminder.enabled()
                    if(failure)status=R.string.archive_backup_restore_failed
                }
            }
        }
        operation?.invokeOnCompletion{password?.fill('\u0000')}
    }
    private fun closeGenerationInventory(){
        if(emergencyPlan!=null)lock() else generationInventory=null
    }
    private fun listGenerations(){
        val active=archive?:return
        if(busy||!active.isAuthorized()||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
        val stamp=generation
        val selectedVault=vault
        busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
                    selectedVault.generations{
                        if(!job.isActive||!active.isAuthorized()||!callsPermitArchive())throw CancellationException("Archive locked")
                    }
                }}
                if(stamp==generation&&active.isAuthorized())generationInventory=result
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun switchGeneration(target:ArchiveGeneration,password:CharArray?){
        val active=archive
        if(busy||!resumed||active?.isAuthorized()!=true||!callsPermitArchive()||BackgroundAsrCoordinator.active.value||
            target.active||generationInventory?.generations?.contains(target)!=true||
            (target.passwordProtected&&(password==null||password.size !in 8..256))){
            password?.fill('\u0000');return
        }
        if(target.passwordProtected&&!settings.passwordAllowed()){
            password?.fill('\u0000');status=R.string.archive_password_wait;return
        }
        if(target.passwordProtected)settings.passwordAttempt()
        val selectedVault=vault
        val stamp=generation
        val switched=java.util.concurrent.atomic.AtomicBoolean(false)
        generationTarget=null;generationInventory=null
        busy=true;backupRunning=true;backupVerifying=true;backupProgress=0L
        closePlayer()
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                withContext(Dispatchers.IO){WRITER.withLock{
                    val guard={if(!job.isActive||!active.isAuthorized()||!callsPermitArchive())throw CancellationException("Switch cancelled")}
                    selectedVault.switchGeneration(target.id,password,guard,::resetArchiveAutomation)
                    switched.set(true)
                    if(target.passwordProtected)settings.passwordSuccess()
                }}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_backup_restore_failed}
            finally{
                password?.fill('\u0000')
                if(switched.get()||runCatching{!selectedVault.isCurrent()}.getOrDefault(true)){lock();finish()}
                else if(stamp==generation){
                    busy=false;backupRunning=false
                    autoArchivePeers=settings.autoArchivePeerHistory;autoAsr=settings.autoAsr;autoImportOnUnlock=settings.autoImportOnUnlock;asrReminderEnabled=asrReminder.enabled()
                }
            }
        }
        operation?.invokeOnCompletion{password?.fill('\u0000')}
    }
    @Composable private fun GenerationControls(){
        if(unlocked)TextButton(enabled=!busy,onClick=::listGenerations){Text(stringResource(R.string.archive_generations))}
        else if(recoveryPermit==null&&backupSelection==null)TextButton(
            enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&!passwordMode,onClick=::beginEmergencyRecovery){
            Text(stringResource(R.string.archive_emergency_recovery))
        }
        generationInventory?.let{inventory->
            if(generationTarget==null)AlertDialog(onDismissRequest=::closeGenerationInventory,
                title={Text(stringResource(R.string.archive_generations))},
                text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){
                    Text(stringResource(R.string.archive_generations_notice))
                    if(emergencyPlan!=null)Text(stringResource(R.string.archive_emergency_notice))
                    if(emergencyPlan?.pointerInvalid==true)Text(stringResource(R.string.archive_emergency_pointer_invalid),color=MaterialTheme.colorScheme.error)
                    if(inventory.incomplete>0)Text(stringResource(R.string.archive_generations_incomplete,inventory.incomplete))
                    for(row in inventory.generations){
                        val name=if(row.id==ArchiveGenerationLayout.LEGACY)stringResource(R.string.archive_generation_original) else row.id
                        Text(name,style=MaterialTheme.typography.bodySmall)
                        Text(stringResource(if(row.passwordProtected)R.string.archive_generation_password else R.string.archive_generation_device))
                        if(row.active)Text(stringResource(R.string.archive_generation_active))
                        else TextButton(enabled=!busy&&(emergencyPlan==null||recoveryDeviceConfirmed||row.passwordProtected),onClick={generationTarget=row}){Text(stringResource(R.string.archive_generation_switch))}
                    }
                }},
                confirmButton={TextButton(onClick=::closeGenerationInventory){Text(stringResource(R.string.close))}})
        }
        generationTarget?.let{target->
            key(target.id){
                var password by remember{mutableStateOf("")}
                var consent by remember{mutableStateOf(false)}
                AlertDialog(onDismissRequest={generationTarget=null},
                    title={Text(stringResource(R.string.archive_generation_switch))},
                    text={Column(Modifier.verticalScroll(rememberScrollState())){
                        Text(stringResource(R.string.archive_generation_switch_notice))
                        if(target.passwordProtected)OutlinedTextField(password,{password=it.take(256)},Modifier.fillMaxWidth(),
                            singleLine=true,label={Text(stringResource(R.string.archive_password))},
                            visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=consent,onCheckedChange={consent=it})
                            Text(stringResource(R.string.archive_backup_restore_consent))
                        }
                    }},
                    confirmButton={TextButton(enabled=consent&&(!target.passwordProtected||password.length>=8),onClick={
                        val chars=if(target.passwordProtected)password.toCharArray()else null
                        password="";if(emergencyPlan!=null)recoverSavedGeneration(target,chars) else switchGeneration(target,chars)
                    }){Text(stringResource(R.string.archive_generation_switch))}},
                    dismissButton={TextButton(onClick={generationTarget=null}){Text(stringResource(R.string.archive_cancel))}})
            }
        }
    }

    @Composable private fun BackupControls(){
        val selection=backupSelection
        if(selection==null&&!backupRunning){
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton(enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&recoveryPermit==null&&!passwordMode,onClick={chooseBackup(BackupAction.EXPORT)}){
                    Text(stringResource(R.string.archive_backup_export))
                }
                TextButton(enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&recoveryPermit==null&&!passwordMode,onClick={chooseBackup(BackupAction.VERIFY)}){
                    Text(stringResource(R.string.archive_backup_verify))
                }
            }
            TextButton(enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&recoveryPermit==null&&!passwordMode,onClick={chooseBackup(BackupAction.RESTORE)}){
                Text(stringResource(R.string.archive_backup_restore))
            }
        }
        if(selection!=null&&selection.action!=BackupAction.VERIFY&&!unlocked){
            Text(stringResource(R.string.archive_backup_reauth))
            TextButton(enabled=!busy&&!awaitingCredential,onClick={backupSelection=null;status=null}){
                Text(stringResource(R.string.archive_cancel))
            }
        }
        if(selection!=null&&(selection.action==BackupAction.VERIFY||unlocked)&&!busy){
            key(selection){
                var password by remember{mutableStateOf("")}
                var repeat by remember{mutableStateOf("")}
                val exporting=selection.action==BackupAction.EXPORT
                val restoring=selection.action==BackupAction.RESTORE
                var consent by remember{mutableStateOf(false)}
                var deepVerify by remember{mutableStateOf(false)}
                var includeRecentPeers by remember{mutableStateOf(false)}
                val actionLabel=when(selection.action){
                    BackupAction.EXPORT->R.string.archive_backup_export
                    BackupAction.VERIFY->R.string.archive_backup_verify
                    BackupAction.RESTORE->R.string.archive_backup_restore
                }
                AlertDialog(onDismissRequest={backupSelection=null},
                    title={Text(stringResource(actionLabel))},
                    text={Column(Modifier.verticalScroll(rememberScrollState())){
                        Text(stringResource(if(exporting)R.string.archive_backup_notice else if(restoring)R.string.archive_backup_restore_notice else R.string.archive_backup_verify_notice))
                        OutlinedTextField(password,{password=it.take(256)},Modifier.fillMaxWidth(),singleLine=true,
                            label={Text(stringResource(R.string.archive_password))},
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                            visualTransformation=PasswordVisualTransformation())
                        if(exporting)OutlinedTextField(repeat,{repeat=it.take(256)},Modifier.fillMaxWidth(),singleLine=true,
                            label={Text(stringResource(R.string.archive_password_repeat))},
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                            visualTransformation=PasswordVisualTransformation())
                        if(exporting)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=includeRecentPeers,onCheckedChange={includeRecentPeers=it})
                            Text(stringResource(R.string.peer_history_backup_opt_in))
                        }
                        if(selection.action==BackupAction.VERIFY)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=deepVerify,onCheckedChange={deepVerify=it})
                            Text(stringResource(R.string.archive_backup_verify_deep))
                        }
                        if(restoring)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=consent,onCheckedChange={consent=it})
                            Text(stringResource(R.string.archive_backup_restore_consent))
                        }
                    }},
                    confirmButton={TextButton(enabled=(if(exporting)password.length>=12&&password==repeat else password.length>=8)&&(!restoring||consent),
                        onClick={
                            val chars=password.toCharArray();password="";repeat=""
                            runArchiveBackup(selection,chars,deepVerify,includeRecentPeers)
                        }){Text(stringResource(actionLabel))}},
                    dismissButton={TextButton(onClick={password="";repeat="";backupSelection=null}){
                        Text(stringResource(R.string.archive_cancel))
                    }})
            }
        }
        if(backupRunning){
            Text(stringResource(if(backupVerifying)R.string.archive_backup_verifying else R.string.archive_backup_writing,
                backupProgress/(1024.0*1024.0)))
            TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}
        }
        backupReport?.let{report->
            AlertDialog(onDismissRequest={backupReport=null},
                title={Text(stringResource(R.string.archive_backup_verified))},
                text={Column{
                    Text(stringResource(R.string.archive_backup_report,report.files,report.ciphertextBytes/(1024.0*1024.0)))
                    Text(stringResource(if(backupDeepVerified)R.string.archive_backup_deep_verified else R.string.archive_backup_container_only))
                }},
                confirmButton={TextButton(onClick={backupReport=null}){Text(stringResource(R.string.close))}})
        }
    }

    private fun closePlayer() {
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

    private fun requestPlaybackFocus(): Boolean {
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

    private fun openPlayback(record: ArchiveRecording, startAtMs: Long = 0) {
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

    private fun togglePlayback() {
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

    private fun seekPlayback(target: Int) {
        if (!ready || archive?.isAuthorized() != true) return
        try { player?.seekTo(target.coerceIn(0,durationMs)); positionMs = target.coerceIn(0,durationMs) }
        catch (_: Exception) { closePlayer(); status = R.string.archive_playback_error }
    }

    private fun nextSpeed() {
        val p = player ?: return
        if (!ready || !playing || archive?.isAuthorized() != true) return
        val options = listOf(0.5f,1f,1.25f,1.5f,2f,3f)
        val next = options[(options.indexOf(speed)+1)%options.size]
        try { p.playbackParams = p.playbackParams.setSpeed(next); speed = next }
        catch (_: Exception) { status = R.string.archive_playback_error }
    }

    private fun models() {
        if (!busy) startActivity(Intent(this,AsrModelsActivity::class.java))
    }

    private fun loadTranscript(record: ArchiveRecording) {
        clearQuestion()
        conversationNotes=null
        signalQuality=null
        asrPerformance=null
        suggestionBatch=null
        suggestionRecord=null
        val active = archive ?: return
        if (busy || !active.isAuthorized()) return
        val stamp = generation
        busy = true
        status = null
        operation = lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { active.transcript(record.id) to VoskModelRepository(this@ArchiveActivity).speakerVerified{!active.isAuthorized()} }
                val text=result.first
                if (stamp == generation && active.isAuthorized()) {
                    searchMode = false
                    hits = emptyList()
                    searched = false
                    selectedTranscript = record to text
                    speakerAvailable=result.second
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
            finally { if (stamp == generation) busy = false }
        }
    }

    private fun transcribe(record: ArchiveRecording,diarize:Boolean=false,normalize:Boolean=false) {
        clearQuestion()
        conversationNotes=null
        suggestionBatch=null
        suggestionRecord=null
        val active = archive ?: return
        if (busy || !active.isAuthorized()) return
        signalQuality=null
        asrPerformance=null
        closePlayer()
        val stamp = generation
        busy = true
        transcribing = true
        asrSegments = 0
        status = null
        operation = lifecycleScope.launch {
            val worker = currentCoroutineContext().job
            try {
                val result = withContext(Dispatchers.IO) {
                    WRITER.withLock {
                        val repo = VoskModelRepository(this@ArchiveActivity)
                        val cancelled = { !worker.isActive || !active.isAuthorized() }
                        var segments = 0
                        var quality:PcmSignalQuality?=null
                        var performance:AsrPerformance?=null
                        var setupNanos=0L
                        repo.withEngine(cancelled,diarize,normalize,onQuality={quality=it},
                            onPerformance={performance=it},onModelReady={setupNanos=it}) { engine ->
                            TranscriptionRunner(active).run(listOf(record.id),engine,cancelled,
                                onSegment = { _,_ ->
                                    val count = ++segments
                                    runOnUiThread { if (stamp == generation && transcribing) asrSegments = count }
                                })
                        }
                        Triple(active.transcript(record.id),repo.speakerVerified(cancelled),quality to performance?.let{AsrRunReport(record.id,it,setupNanos,diarize)})
                    }
                }
                if (stamp == generation && active.isAuthorized()) {
                    searchMode = false
                    hits = emptyList()
                    searched = false
                    selectedTranscript = record to result.first
                    speakerAvailable=result.second
                    signalQuality=result.third.first?.let{record.id to it}
                    asrPerformance=result.third.second
                }
            } catch (e: CancellationException) {
                if (stamp == generation) status = R.string.archive_asr_cancelled
                throw e
            } catch (_: Exception) { if (stamp == generation) status = R.string.archive_asr_error }
            catch (_: LinkageError) { if (stamp == generation) status = R.string.archive_asr_error }
            finally { if (stamp == generation) { busy = false; transcribing = false } }
        }
    }

    private fun autoPower():AutoAsrPolicy.Power{
        val battery=runCatching{registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))}.getOrNull()
        val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1
        val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,-1)?:-1
        val percent=if(level>=0&&scale>0&&level<=scale)(level.toLong()*100/scale).toInt() else null
        val charging=runCatching{getSystemService(BatteryManager::class.java)?.isCharging}.getOrNull()
        val manager=getSystemService(PowerManager::class.java)
        val saver=runCatching{manager?.isPowerSaveMode}.getOrNull()
        val hot=if(Build.VERSION.SDK_INT>=29)runCatching{
            manager?.currentThermalStatus?.let{it>=PowerManager.THERMAL_STATUS_SEVERE}
        }.getOrNull() else false
        return AutoAsrPolicy.Power(charging,percent,saver,hot)
    }
    private fun checkAutoAsr(){
        if(!resumed||!unlocked||archive?.isAuthorized()!=true)return
        if(autoRunning){
            val block=autoAsr.powerBlock(autoPower())
            if(block!=null){
                autoPowerBlock=block
                autoPaused=true
                operation?.cancel()
            }
        }else maybeAutoAsr()
    }
    private fun applyAsrRecovery(result:AsrRecoveryState){
        when(result){
            is AsrRecoveryState.Ready->{
                pendingQueue=result.queue
                autoQueueWarning=result.deferred
                asrQueueUnavailable=false
            }
            AsrRecoveryState.Unavailable->{
                pendingQueue=null
                asrQueueUnavailable=true
                autoPowerBlock=null
            }
        }
    }
    private fun retryAsrRecovery(){
        val active=archive?:return
        if(busy||catalogFailures>0||!active.isAuthorized()||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
        val stamp=generation
        val policy=autoAsr
        busy=true
        operation=lifecycleScope.launch{
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
                    active.inspectImportAsr(policy,VoskModelRepository.SMALL_RU.sha256)
                }}
                if(stamp==generation&&active.isAuthorized())applyAsrRecovery(result)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun diagnoseAsr(fullAudio:Boolean){
        val active=archive?:return
        if(busy||!active.isAuthorized()||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
        val stamp=generation
        showAsrDiagnostic=true;asrDiagnostic=null;diagnosticProgress=0;busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val report=withContext(Dispatchers.IO){WRITER.withLock{
                    active.diagnoseAsr(fullAudio,{!job.isActive||!callsPermitArchive()}){done,total->
                        runOnUiThread{if(stamp==generation&&active.isAuthorized())diagnosticProgress=if(total==0)100 else (done.toLong()*100/total).toInt()}
                    }
                }}
                if(stamp==generation&&active.isAuthorized()){asrDiagnostic=report;diagnosticProgress=100}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun quarantineAsrQueue(){
        val active=archive?:return
        if(busy||catalogFailures>0||!asrQueueUnavailable||!active.isAuthorized()||!callsPermitArchive()||
            asrDiagnostic?.queueState!=ArchiveAsrDiagnostic.QueueState.UNAVAILABLE)return
        val stamp=generation
        val policy=autoAsr
        busy=true;autoAttempted=true
        operation=lifecycleScope.launch{
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
                    val moved=active.quarantineUnavailableQueue()
                    moved to active.inspectImportAsr(policy,VoskModelRepository.SMALL_RU.sha256)
                }}
                if(stamp==generation&&active.isAuthorized()){
                    applyAsrRecovery(result.second)
                    asrDiagnostic=null
                    status=if(result.first)R.string.archive_asr_quarantined else R.string.archive_asr_queue_retry
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun maybeAutoAsr(){
        if(asrQueueUnavailable||catalogFailures>0)return
        val q=pendingQueue?:return
        if(autoAttempted||autoAsr.mode==AutoAsrPolicy.Mode.MANUAL||!q.automatic||
            q.modelHash!=VoskModelRepository.SMALL_RU.sha256||q.remaining==0||
            !resumed||!started||!unlocked||archive?.isAuthorized()!=true)return
        val power=autoPower()
        autoPowerBlock=autoAsr.powerBlock(power)
        if(autoPowerBlock!=null||!AutoAsrPolicy.canStart(autoAsr,q,true,
            busy||backupSelection!=null||textExportSelection!=null||backupReport!=null||generationInventory!=null||generationTarget!=null||playingRecord!=null||showAutoSettings||showAsrDiagnostic||confirmQuarantine||showPendingRecordings||showSystemHistory||storageDialog||
                confirmSkip!=null||confirmClear||confirmBatch!=null||confirmAutoImport||confirmBackgroundAsr!=null||confirmDiarization||privateEditor!=null||
                questionOpen||archiveQuestionOpen||relatedOpen||conversationNotes!=null||speakerEdit!=null||textEdit!=null||confirmRetranscribe||removeTaskId!=null||confirmReminders||taskProposal!=null||preview!=null,
            callsPermitArchive(),java.time.LocalTime.now().hour,power.charging==true))return
        runBatch(automatic=true)
    }
    private fun updateAutoAsr(value:AutoAsrPolicy){
        if(busy)return
        autoAsr=value
        settings.autoAsr=value
        if(asrReminderEnabled){
            runCatching{asrReminder.configure(value.mode==AutoAsrPolicy.Mode.SCHEDULED,value.hour)}
                .onFailure{status=R.string.archive_io_error}
            asrReminderEnabled=asrReminder.enabled()
        }
    }
    private fun toggleAsrReminder(enable:Boolean){
        if(busy||archive?.isAuthorized()!=true)return
        if(enable&&autoAsr.mode!=AutoAsrPolicy.Mode.SCHEDULED)return
        if(enable&&!asrReminder.permitted()){
            if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),7421)
            status=R.string.archive_reminder_permission
            return
        }
        runCatching{asrReminder.configure(enable,autoAsr.hour)}.onFailure{status=R.string.archive_io_error}
        asrReminderEnabled=asrReminder.enabled()
    }
    private fun startBackgroundAsr(expected:PendingAsrQueue){
        val active=archive?:return
        if(busy||catalogFailures>0||asrQueueUnavailable||!resumed||!active.isAuthorized()||!callsPermitArchive()||
            pendingQueue!=expected||BackgroundAsrCoordinator.active.value)return
        if(!BackgroundAsrService.permitted(this)){
            if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),7424)
            status=R.string.archive_reminder_permission
            return
        }
        val stamp=generation
        val policy=autoAsr
        val gate=BackgroundAsrService.gate(applicationContext,policy)
        busy=true
        closePlayer()
        operation=lifecycleScope.launch{
            var grant:AsrQueueAccess?=null
            try{
                withContext(Dispatchers.IO){
                    WRITER.withLock{
                        grant=active.authorizeBackgroundAsrQueue(expected,SystemClock::elapsedRealtime,AsrQueueAccess.MAX_DURATION_MS){
                            gate.allowed()
                        }
                    }
                }
                if(stamp!=generation||!resumed||!active.isAuthorized()||!callsPermitArchive())return@launch
                val access=requireNotNull(grant)
                if(BackgroundAsrCoordinator.launch(this@ArchiveActivity,access,gate)){
                    grant=null // ownership transferred; foreground UI is revoked.
                    lock()
                }else status=R.string.archive_asr_error
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_asr_error}
            finally{grant?.let{it.close();gate.revoke()};if(stamp==generation)busy=false}
        }
    }
    private fun runBatch(ids: List<java.util.UUID>? = null,automatic:Boolean=false) {
        val active = archive ?: return
        if (busy || catalogFailures>0 || asrQueueUnavailable || !active.isAuthorized() || !callsPermitArchive() || BackgroundAsrCoordinator.active.value) return
        autoAttempted=true
        autoRunning=automatic
        autoPaused=false
        if(!automatic)autoPowerBlock=null
        finishedQueue=null
        closePlayer()
        val stamp = generation
        busy = true
        transcribing = true
        asrSegments = 0
        status = null
        operation = lifecycleScope.launch {
            val worker = currentCoroutineContext().job
            try {
                withContext(Dispatchers.IO) {
                    WRITER.withLock {
                        val repo = VoskModelRepository(this@ArchiveActivity)
                        val cancelled = { !worker.isActive || !active.isAuthorized() || !callsPermitArchive() }
                        if (ids != null) {
                            check(active.pendingAsrQueue() == null)
                            active.saveAsrQueue(PendingAsrQueue(VoskModelRepository.SMALL_RU.sha256,ids.distinct()))
                        }
                        val queue = active.pendingAsrQueue() ?: return@withLock
                        if(automatic&&!queue.automatic)return@withLock
                        runOnUiThread { if (stamp == generation) pendingQueue = queue }
                        var segments = 0
                        ResumableAsrRunner(active).runLazy(VoskModelRepository.SMALL_RU.sha256,
                            withEngine={action->repo.withEngine(cancelled){engine->action(engine)}},cancelled=cancelled,
                            progress={update->runOnUiThread{if(stamp==generation&&active.isAuthorized()){
                                pendingQueue=update
                                if(update.remaining==0)finishedQueue=update
                            }}},
                            onSegment={_,_->
                                val count=++segments
                                runOnUiThread{if(stamp==generation&&transcribing)asrSegments=count}
                            })
                    }
                }
            } catch (e: CancellationException) {
                if (stamp == generation) status = if(autoPaused)R.string.archive_auto_asr_paused else R.string.archive_asr_cancelled
                throw e
            } catch (_: Exception) { if (stamp == generation) status = R.string.archive_asr_error }
            catch (_: LinkageError) { if (stamp == generation) status = R.string.archive_asr_error }
            finally {
                if (stamp == generation) {
                    withContext(NonCancellable) {
                        try {
                            val q = withContext(Dispatchers.IO) { WRITER.withLock { active.pendingAsrQueue() } }
                            if (stamp == generation) pendingQueue = q
                        } catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
                    }
                    if (stamp == generation) { busy = false; transcribing = false; autoRunning=false }
                }
            }
        }
    }

    private fun changeQueue(skip: Boolean,expected:PendingAsrQueue?=null) {
        val active = archive ?: return
        if (busy || catalogFailures>0 || asrQueueUnavailable || !active.isAuthorized()) return
        val stamp = generation
        busy = true
        operation = lifecycleScope.launch {
            try {
                val q = withContext(Dispatchers.IO) {
                    WRITER.withLock {
                        val current = active.pendingAsrQueue()
                        if(skip){
                            if(current==null||current!=expected||current.remaining==0)return@withLock current to null
                            val next=current.advanceSkipped()
                            active.saveAsrQueue(next)
                            if(next.remaining==0){
                                active.clearAsrQueue()
                                return@withLock null to next
                            }
                            next to null
                        }else{
                            active.clearAsrQueue()
                            null to null
                        }
                    }
                }
                if (stamp == generation && active.isAuthorized()) {pendingQueue=q.first;finishedQueue=q.second}
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
            finally { if (stamp == generation) busy = false }
        }
    }

    private fun correctTranscript(record:ArchiveRecording,index:Int,segment:TranscriptSegment,replacement:String?){
        val active=archive?:return
        if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
        val stamp=generation
        busy=true;status=null
        operation=lifecycleScope.launch{
            try{
                val updated=withContext(Dispatchers.IO){WRITER.withLock{
                    active.correctTranscript(record.id,index,TaskSourceFingerprint.of(segment),replacement)
                }}
                if(stamp==generation&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id){
                    selectedTranscript=record to updated
                    clearQuestion()
                    conversationNotes=null
                    suggestionBatch=null;suggestionRecord=null;taskProposal=null
                    hits=emptyList();searched=false
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }

    private fun changeSpeaker(record:ArchiveRecording,index:Int,segment:TranscriptSegment,number:Int?) {
        val active=archive ?: return
        if(busy || !active.isAuthorized())return
        val stamp=generation
        busy=true
        status=null
        operation=lifecycleScope.launch {
            try {
                val updated=withContext(Dispatchers.IO){WRITER.withLock{
                    active.labelSpeaker(record.id,index,TaskSourceFingerprint.of(segment),number)
                }}
                if(stamp==generation && active.isAuthorized() && selectedTranscript?.first?.id==record.id) {
                    selectedTranscript=record to updated
                    clearQuestion()
                    conversationNotes=null
                    suggestionBatch=null
                    suggestionRecord=null
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }

    private fun clearQuestion(){
        questionOpen=false;questionReport=null;questionFailed=false
        archiveQuestionOpen=false;archiveQuestionReport=null;archiveQuestionFailed=false
        relatedOpen=false;relatedReport=null;relatedFailed=false
    }
    private fun findRelated(record:ArchiveRecording,fileQuery:String){
        val active=archive?:return
        if(busy||!resumed||!relatedOpen||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
        val stamp=generation
        busy=true;analysisRunning=true;relatedFailed=false;relatedReport=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val report=withContext(Dispatchers.IO){WRITER.withLock{
                    active.relatedConversations(record.id,fileQuery){!job.isActive||!callsPermitArchive()}
                }}
                if(stamp==generation&&resumed&&relatedOpen&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id)relatedReport=report
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation&&relatedOpen)relatedFailed=true}
            finally{if(stamp==generation){busy=false;analysisRunning=false}}
        }
    }

    private fun navigateRelated(id:UUID,ms:Long?){
        val record=rows.firstOrNull{it.id==id}
        clearQuestion()
        if(record==null||busy||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()){
            status=R.string.archive_io_error;return
        }
        if(ms==null)loadTranscript(record)else playAt(record,ms)
    }

    private fun askArchive(query:String,fileQuery:String){
        val active=archive?:return
        if(busy||!resumed||!archiveQuestionOpen||!searchMode||!active.isAuthorized()||!callsPermitArchive())return
        val stamp=generation
        busy=true;analysisRunning=true;archiveQuestionFailed=false;archiveQuestionReport=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val report=withContext(Dispatchers.IO){WRITER.withLock{
                    active.questionArchive(query,fileQuery){!job.isActive||!callsPermitArchive()}
                }}
                if(stamp==generation&&resumed&&archiveQuestionOpen&&searchMode&&active.isAuthorized())archiveQuestionReport=report
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation&&archiveQuestionOpen)archiveQuestionFailed=true}
            finally{if(stamp==generation){busy=false;analysisRunning=false}}
        }
    }

    private fun askConversation(record:ArchiveRecording,query:String){
        val active=archive?:return
        if(busy||!resumed||!questionOpen||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
        val stamp=generation
        busy=true;analysisRunning=true;questionFailed=false;questionReport=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val report=withContext(Dispatchers.IO){WRITER.withLock{
                    active.questionConversation(record.id,query){!job.isActive||!callsPermitArchive()}
                }}
                if(stamp==generation&&resumed&&questionOpen&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id)questionReport=report
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation&&questionOpen)questionFailed=true}
            finally{if(stamp==generation){busy=false;analysisRunning=false}}
        }
    }

    private fun analyzeConversation(record:ArchiveRecording){
        val active=archive?:return
        if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
        val stamp=generation
        busy=true;analysisRunning=true;status=null;conversationNotes=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val report=withContext(Dispatchers.IO){WRITER.withLock{
                    active.analyzeConversation(record.id){!job.isActive||!callsPermitArchive()}
                }}
                if(stamp==generation&&resumed&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id)conversationNotes=report
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation){busy=false;analysisRunning=false}}
        }
    }

    private fun findTaskSuggestions(record:ArchiveRecording) {
        val active=archive ?: return
        if(busy || !active.isAuthorized()) return
        val stamp=generation
        busy=true
        status=null
        suggestionBatch=null
        suggestionRecord=null
        operation=lifecycleScope.launch {
            val worker=currentCoroutineContext().job
            try {
                val result=withContext(Dispatchers.IO){active.suggestTasks(record.id,{!worker.isActive})}
                if(stamp==generation && active.isAuthorized() && selectedTranscript?.first?.id==record.id) {
                    suggestionRecord=record.id
                    suggestionBatch=result
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation) status=R.string.archive_io_error}
            finally{if(stamp==generation) busy=false}
        }
    }

    private fun taskWork(updatePlan:Boolean=true,action: (AuthorizedArchive)->PrivateTaskLedger) {
        val active=archive ?: return
        if (busy || !active.isAuthorized()) return
        val stamp=generation
        busy=true
        status=null
        operation=lifecycleScope.launch {
            try {
                val ledger=withContext(Dispatchers.IO) { WRITER.withLock {
                    if(updatePlan && reminders.enabled()) reminders.invalidate()
                    val updated=action(active)
                    if(updatePlan && reminders.enabled() && active.isAuthorized()) reminders.replace(PrivateReminderPlan.from(updated,java.time.ZoneId.systemDefault(),java.time.Instant.now()))
                    updated
                } }
                if (stamp==generation && active.isAuthorized()) {
                    taskLedger=ledger;remindersEnabled=reminders.enabled()
                    val confirmed=ledger.tasks.mapNotNull{it.evidence}.toSet()
                    suggestionBatch=suggestionBatch?.let{batch->batch.copy(items=batch.items.filterNot{it.proposal.evidence in confirmed})}
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (stamp==generation) status=R.string.archive_io_error }
            finally { if (stamp==generation) busy=false }
        }
    }

    private fun toggleReminders(enable:Boolean) {
        if(archive?.isAuthorized()!=true || busy) return
        if(enable && !reminders.permitted()) {
            if(android.os.Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),7413)
            status=R.string.archive_reminder_permission
            return
        }
        taskWork(updatePlan=false) { active ->
            val ledger=active.tasks()
            check(active.isAuthorized())
            reminders.setEnabled(enable)
            if(enable && active.isAuthorized()) reminders.replace(PrivateReminderPlan.from(ledger,java.time.ZoneId.systemDefault(),java.time.Instant.now()))
            ledger
        }
    }
    private fun checkTaskEvidence(id:String){
        val active=archive?:return
        if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive())return
        val stamp=generation
        busy=true;evidenceReview=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{active.reviewTaskEvidence(id){!job.isActive||!callsPermitArchive()}}}
                if(stamp==generation&&active.isAuthorized()&&taskMode)evidenceReview=result
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun showTasks() {
        clearQuestion()
        conversationNotes=null
        searchMode=false
        selectedTranscript=null
        hits=emptyList()
        searched=false
        taskMode=true
        suggestionBatch=null
        suggestionRecord=null
        taskWork { it.tasks() }
    }

    private fun searchTranscripts(query: String, phraseOnly: Boolean, fileQuery: String,speaker:Int) {
        val active = archive ?: return
        if (busy || query.isBlank() || !active.isAuthorized()) return
        val stamp = generation
        busy = true
        hits = emptyList()
        searched = false
        status = null
        operation = lifecycleScope.launch {
            val worker = currentCoroutineContext().job
            try {
                val result = withContext(Dispatchers.IO) {
                    val ids = if (fileQuery.isBlank()) null else ArchiveCatalog.filter(active.inspectCatalog().records,fileQuery).map { it.id }.toSet()
                    active.searchAvailableTranscripts(query,TranscriptSearchFilter(ids,phraseOnly,speaker.takeIf{it>0},speaker<0),cancelled = { !worker.isActive })
                }
                if (stamp == generation && active.isAuthorized()) { hits = result.hits; searchMetadataFailures=result.metadataFailures; searchTranscriptFailures=result.transcriptFailures; searched = true }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
            finally { if (stamp == generation) busy = false }
        }
    }

    private fun playAt(record: ArchiveRecording, ms: Long) {
        if (playingRecord?.id == record.id && ready) seekPlayback(ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        else openPlayback(record,ms)
    }

    private fun chooseFolder() {
        if (!unlocked || busy) return
        picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        })
    }

    private fun scan(automatic:Boolean=false) {
        val active = archive ?: return
        val uri = settings.folder ?: return
        if (busy || catalogFailures>0 || !active.isAuthorized() || !callsPermitArchive() || BackgroundAsrCoordinator.active.value) return
        val stamp = generation
        busy = true
        scanning=true
        status = null
        preview = null
        progress = null
        operation = lifecycleScope.launch {
            val job=currentCoroutineContext().job
            try {
                val result = withContext(Dispatchers.IO) { XiaomiCallSource(contentResolver).scan(uri){
                    !job.isActive||!active.isAuthorized()||!callsPermitArchive()
                } }
                if (stamp == generation && active.isAuthorized()) preview = result
            } catch (e: CancellationException) {
                if(stamp==generation){autoAttempted=true;status=R.string.archive_import_stopped}
                throw e
            }
            catch (_: Exception) { if (stamp == generation) {autoAttempted=true;status = R.string.archive_io_error} }
            finally { if (stamp == generation) {busy = false;scanning=false} }
            if(automatic&&stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()&&preview?.isNotEmpty()==true)importBatch()
            else if(stamp==generation&&preview?.isEmpty()==true)preview=null
        }
    }

    private fun importBatch() {
        val active = archive ?: return
        val sources = preview ?: return
        if (busy || catalogFailures>0 || !active.isAuthorized() || !callsPermitArchive() || BackgroundAsrCoordinator.active.value) return
        val policy=autoAsr
        val stamp = generation
        busy = true
        importing = true
        status = null
        operation = lifecycleScope.launch {
            val workerJob = currentCoroutineContext().job
            try {
                val result = withContext(Dispatchers.IO) {
                    WRITER.withLock {
                        val hash=VoskModelRepository.SMALL_RU.sha256
                        val intent=hash.takeIf{policy.mode!=AutoAsrPolicy.Mode.MANUAL}
                        val cancelled={ !workerJob.isActive || !active.isAuthorized() || !callsPermitArchive() }
                        var failed:Throwable?=null
                        var decision:AsrRecoveryState=AsrRecoveryState.Unavailable
                        val result=try{
                            BatchImport.run(sources,{source->active.importWithAsrIntent(source,intent,cancelled)},
                                cancelled=cancelled,
                                progress={update->
                                    runOnUiThread{if(stamp==generation&&importing)progress=update}
                                })
                        }catch(e:Throwable){failed=e;throw e}
                        finally{
                            if(active.isAuthorized()&&callsPermitArchive()){
                                try{
                                    decision=active.inspectImportAsr(policy,hash)
                                    val recovered=decision
                                    runOnUiThread{if(stamp==generation&&active.isAuthorized())applyAsrRecovery(recovered)}
                                }catch(e:Exception){
                                    val original=failed
                                    if(original!=null)original.addSuppressed(e) else throw e
                                }
                            }
                        }
                        result to decision
                    }
                }
                if(stamp==generation&&active.isAuthorized()){
                    progress=result.first;applyAsrRecovery(result.second)
                }
            } catch (e: CancellationException) {
                if (stamp == generation) {autoAttempted=true;status = R.string.archive_import_stopped}
                throw e
            } catch (_: Exception) { if (stamp == generation) {autoAttempted=true;status = R.string.archive_io_error} }
            finally {
                if (stamp == generation) {
                    // After cancellation wait for the worker and refresh committed items.
                    withContext(NonCancellable) {
                        try {
                            val latest = withContext(Dispatchers.IO) { WRITER.withLock { active.list() } }
                            if (stamp == generation && active.isAuthorized()) rows=latest
                        } catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
                    }
                    if (stamp == generation) { importing = false; busy = false; if(progress?.processed==sources.size)preview=null }
                }
            }
            if(stamp==generation&&active.isAuthorized())maybeAutoAsr()
        }
    }

    private fun refreshStorage(openDialog:Boolean){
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
                    WRITER.withLock{selectedVault.totalStorage{if(!job.isActive||!active.isAuthorized()||!callsPermitArchive())throw CancellationException("Storage scan cancelled")}}
                }
                if(stamp==generation && active.isAuthorized()){
                    storageUsage=usage
                    val warning=storageThresholds.evaluate(usage)
                    if(!warning.any)ArchiveStorageNotifications.cancel(this@ArchiveActivity)
                    else if(storageNotifications&&!storageAlertSent)
                        storageAlertSent=ArchiveStorageNotifications.publish(this@ArchiveActivity)
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }

    @Composable private fun StorageThresholdMenu(label:Int,value:Int,choices:List<Int>,onChange:(Int)->Unit){
        var expanded by remember{mutableStateOf(false)}
        Text(stringResource(label))
        Box{
            OutlinedButton(enabled=!busy,onClick={expanded=true}){
                Text(if(value==0)stringResource(R.string.storage_warning_off) else stringResource(R.string.storage_warning_mib,value))
            }
            DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
                for(choice in choices)DropdownMenuItem(
                    text={Text(if(choice==0)stringResource(R.string.storage_warning_off) else stringResource(R.string.storage_warning_mib,choice))},
                    onClick={expanded=false;onChange(choice)})
            }
        }
    }

    @Composable private fun StorageDialog(){
        AlertDialog(onDismissRequest={if(!busy)storageDialog=false},
            title={Text(stringResource(R.string.storage_warning_title))},
            text={
                Column(Modifier.heightIn(max=420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text(stringResource(R.string.storage_warning_scope))
                    storageUsage?.let{
                        val mib=ArchiveStorageThresholds.MIB.toDouble()
                        Text(stringResource(R.string.storage_warning_usage,it.archiveBytes/mib,it.freeBytes/mib))
                    }
                    StorageThresholdMenu(R.string.storage_warning_archive_limit,storageThresholds.archiveMiB,
                        ArchiveStorageThresholds.ARCHIVE_CHOICES){
                        storageThresholds=storageThresholds.copy(archiveMiB=it);settings.storageThresholds=storageThresholds
                    }
                    StorageThresholdMenu(R.string.storage_warning_free_limit,storageThresholds.freeMiB,
                        ArchiveStorageThresholds.FREE_CHOICES){
                        storageThresholds=storageThresholds.copy(freeMiB=it);settings.storageThresholds=storageThresholds
                    }
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Switch(checked=storageNotifications,enabled=!busy,onCheckedChange={
                            storageNotifications=it;settings.storageNotifications=it
                            if(!it)ArchiveStorageNotifications.cancel(this@ArchiveActivity)
                            else storageAlertSent=false
                        })
                        Text(stringResource(R.string.storage_warning_notifications),modifier=Modifier.padding(start=8.dp))
                    }
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(enabled=!busy,onClick={refreshStorage(true)}){
                        Text(stringResource(R.string.storage_warning_refresh))
                    }
                }
            },
            confirmButton={TextButton(enabled=!busy,onClick={storageDialog=false}){Text(stringResource(R.string.close))}},
            dismissButton={if(busy)TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}})
    }

    private suspend fun recentPeerSnapshot():List<PeerHistoryEntry> =
        CallLogRepository(applicationContext).snapshot().map{it.toPeerHistory()}

    private fun saveRecentPeerHistory(){
        val active=archive?:return
        if(busy||!showSystemHistory||!active.isAuthorized()||!callsPermitArchive())return
        val stamp=generation
        busy=true;peerSaveFailed=false
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val saved=withContext(Dispatchers.IO){WRITER.withLock{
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

    private fun configurePeerAutoArchive(enabled:Boolean){
        if(busy||!showSystemHistory||archive?.isAuthorized()!=true||!resumed||!callsPermitArchive())return
        settings.autoArchivePeerHistory=enabled
        autoArchivePeers=enabled
    }

    private fun removeProtectedPeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>){
        val active=archive?:return
        if(busy||!showSystemHistory||!active.isAuthorized()||!resumed||!callsPermitArchive()||expected!=protectedPeerRows)return
        // Explicit deletion must not be silently undone by auto-saving the recent journal.
        configurePeerAutoArchive(false)
        val stamp=generation
        busy=true;peerSaveFailed=false
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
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

    private fun removeRecentPeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>){
        val active=archive?:return
        if(busy||!showSystemHistory||!active.isAuthorized()||!resumed||!callsPermitArchive()||expected!=recentPeerRows)return
        val stamp=generation
        busy=true;peerSaveFailed=false
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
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

    private fun openSystemHistory(){
        val active=archive?:return
        if(busy||!active.isAuthorized())return
        val stamp=generation
        val requested=requestedHistoryScope
        val autoSave=autoArchivePeers&&resumed
        busy=true;historyPreview=null;historyAdded=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val saved=withContext(Dispatchers.IO){WRITER.withLock{
                    Triple(active.systemHistory{!job.isActive},active.systemCallLinks{!job.isActive},active.peerHistory{!job.isActive})
                }}
                val directory=withContext(Dispatchers.IO){
                    job.ensureActive()
                    try{SystemHistoryDirectory(PhoneContactsRepository(applicationContext).list())}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                }
                val recent=withContext(Dispatchers.IO){
                    job.ensureActive()
                    if(!active.isAuthorized())throw SecurityException("Archive locked")
                    try{recentPeerSnapshot()}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                }
                val archived=if(autoSave&&recent!=null)withContext(Dispatchers.IO){WRITER.withLock{
                    try{active.savePeerHistory(recent){!job.isActive||!callsPermitArchive()}}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                }}else saved.third
                val protected=archived?:saved.third
                val peers=if(recent==null)null else withContext(Dispatchers.IO){
                    try{ArchivedPeerHistory.view(protected,recent){job.ensureActive();if(!active.isAuthorized())throw SecurityException("Archive locked")}}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                }
                if(stamp==generation&&active.isAuthorized()){
                    activeHistoryScope=requested
                    requestedHistoryScope=null
                    protectedPeerRows=protected
                    recentPeerRows=recent
                    peerHistory=peers?:protected
                    peerArchivedCount=protected.size
                    peerSaveFailed=autoSave&&(archived==null||recent==null)
                    peerHistoryUnavailable=peers==null
                    unifiedHistory=true
                    systemHistory=saved.first
                    historyLinkCounts=SystemHistoryDirectory.linkCounts(saved.second)
                    historyDirectory=directory?:SystemHistoryDirectory()
                    historyContactsUnavailable=directory==null
                    showSystemHistory=true
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }

    private fun scanSystemHistory(){
        val active=archive?:return
        if(busy||!active.isAuthorized()||!ExperimentalDialer.isHeld(this))return
        if(!SystemCallLogSource.allowed(this)){
            lock()
            historyPermission.launch(Manifest.permission.READ_CALL_LOG)
            return
        }
        val stamp=generation
        busy=true;historyPreview=null;historyAdded=null
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){
                    SystemCallLogSource.scan(applicationContext){
                        job.ensureActive()
                        if(!active.isAuthorized())throw SecurityException("Archive locked")
                    }
                }
                if(stamp==generation&&active.isAuthorized())historyPreview=result
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.system_history_denied}
            finally{if(stamp==generation)busy=false}
        }
    }

    private fun importSystemHistory(selected:List<SystemCallEntry>?=null){
        val active=archive?:return
        val preview=historyPreview?:return
        val selectedKeys=selected?.mapTo(HashSet()){SystemCallHistory.key(it)}
        // Use the current preview as the authority, never caller-supplied row data.
        val entries=if(selectedKeys==null)preview.entries else preview.entries.filter{SystemCallHistory.key(it) in selectedKeys}
        if(entries.isEmpty())return
        if(busy||!active.isAuthorized()||!SystemCallLogSource.allowed(this))return
        val stamp=generation
        busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){
                    WRITER.withLock{
                        if(!SystemCallLogSource.allowed(applicationContext))throw SecurityException("Role lost")
                        // Role rechecked before the commit guard returns; no automatic role/permission request.
                        active.importSystemHistory(entries){!job.isActive||!active.isAuthorized()||!SystemCallLogSource.allowed(applicationContext)}
                    }
                }
                if(stamp==generation&&active.isAuthorized()){
                    systemHistory=result.entries;historyAdded=result.added;historyPreview=null
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }

    private fun openSystemCallLinks(entry:SystemCallEntry){
        val active=archive?:return
        if(busy||!active.isAuthorized()||historyPreview!=null)return
        val stamp=generation
        busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val result=withContext(Dispatchers.IO){WRITER.withLock{
                    val links=active.systemCallLinks{!job.isActive}
                    val records=active.list()
                    links to records
                }}
                if(stamp==generation&&active.isAuthorized()){
                    historyLinks=result.first
                    historyLinkCounts=SystemHistoryDirectory.linkCounts(result.first)
                    rows=result.second
                    val used=result.first.mapTo(HashSet()){it.recordingId}
                    historyLinkCandidates=result.second.filter{it.id !in used&&it.p2pOrigin==null}
                    historyLinkTarget=entry
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun linkSystemCallRecording(entry:SystemCallEntry,recordingId:UUID){
        val active=archive?:return
        if(busy||!active.isAuthorized()||historyPreview!=null)return
        val stamp=generation
        busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val next=withContext(Dispatchers.IO){WRITER.withLock{
                    active.linkSystemCallRecording(SystemCallHistory.key(entry),recordingId){!job.isActive}
                }}
                if(stamp==generation&&active.isAuthorized()){
                    historyLinks=next
                    historyLinkCounts=SystemHistoryDirectory.linkCounts(next)
                    val used=next.mapTo(HashSet()){it.recordingId}
                    historyLinkCandidates=rows.filter{it.id !in used&&it.p2pOrigin==null}
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }
    private fun unlinkSystemCallRecording(entry:SystemCallEntry,recordingId:UUID){
        val active=archive?:return
        if(busy||!active.isAuthorized())return
        val stamp=generation
        busy=true
        operation=lifecycleScope.launch{
            val job=currentCoroutineContext().job
            try{
                val next=withContext(Dispatchers.IO){WRITER.withLock{
                    active.unlinkSystemCallRecording(SystemCallHistory.key(entry),recordingId){!job.isActive}
                }}
                if(stamp==generation&&active.isAuthorized()){
                    historyLinks=next
                    historyLinkCounts=SystemHistoryDirectory.linkCounts(next)
                    val used=next.mapTo(HashSet()){it.recordingId}
                    historyLinkCandidates=rows.filter{it.id !in used&&it.p2pOrigin==null}
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
            finally{if(stamp==generation)busy=false}
        }
    }

    @Composable private fun SystemCallRecordingLinkDialog(){
        val entry=historyLinkTarget?:return
        val key=SystemCallHistory.key(entry)
        val linked=remember(historyLinks,key){CallRecordingAssociations.forCall(historyLinks,key)}
        val recordsById=remember(rows){rows.associateBy{it.id}}
        var query by remember(key){mutableStateOf("")}
        val candidates=remember(historyLinkCandidates,query){
            historyLinkCandidates.filter{query.isBlank()||it.displayName.contains(query.trim(),ignoreCase=true)}
        }
        AlertDialog(onDismissRequest={if(!busy)closeSystemCallLinks()},
            title={Text(stringResource(R.string.system_history_link_title))},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                    historyDirectory.name(entry)?.let{Text(it,style=MaterialTheme.typography.titleMedium)}
                    Text(entry.number?:stringResource(R.string.managed_call_private))
                    Text(DateFormat.getDateTimeInstance().format(Date(entry.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.system_history_linked,linked.size))
                    LazyColumn(Modifier.heightIn(max=140.dp)){
                        items(linked,key={it.recordingId.toString()}){link->
                            val record=recordsById[link.recordingId]
                            Column(Modifier.fillMaxWidth()){
                                Text(record?.displayName?:stringResource(R.string.system_history_missing_recording),maxLines=2)
                                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                    if(record!=null)TextButton(enabled=!busy,onClick={
                                        closeSystemHistory()
                                        openPlayback(record)
                                    }){Text(stringResource(R.string.system_history_open_recording))}
                                    TextButton(enabled=!busy,onClick={unlinkSystemCallRecording(entry,link.recordingId)}){
                                        Text(stringResource(R.string.system_history_unlink))
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(query,{query=it.take(128)},singleLine=true,
                        label={Text(stringResource(R.string.system_history_link_search))},modifier=Modifier.fillMaxWidth())
                    LazyColumn(Modifier.heightIn(max=180.dp)){
                        items(candidates,key={it.id.toString()}){record->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                Text(record.displayName,modifier=Modifier.weight(1f),maxLines=2)
                                TextButton(enabled=!busy,onClick={linkSystemCallRecording(entry,record.id)}){
                                    Text(stringResource(R.string.system_history_link))
                                }
                            }
                        }
                    }
                    if(candidates.isEmpty())Text(stringResource(R.string.system_history_link_none))
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton={TextButton(enabled=!busy,onClick=::closeSystemCallLinks){Text(stringResource(R.string.close))}},
            dismissButton={if(busy)TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}})
    }

    private fun closeSystemHistory(){
        activeHistoryScope=null
        requestedHistoryScope=null
        showSystemHistory=false
        unifiedHistory=false
        peerHistory=emptyList()
        peerHistoryUnavailable=false
        protectedPeerRows=emptyList()
        recentPeerRows=null
        peerArchivedCount=0
        peerSaveFailed=false
        systemHistory=emptyList()
        historyPreview=null
        historyAdded=null
        historyDirectory=SystemHistoryDirectory()
        historyLinkCounts=emptyMap()
        historyContactsUnavailable=false
        closeSystemCallLinks()
    }

    private fun closeSystemCallLinks(){
        historyLinkTarget=null
        historyLinks=emptyList()
        historyLinkCandidates=emptyList()
    }

    private fun historyKindLabel(kind:SystemCallKind)=when(kind){
        SystemCallKind.INCOMING->R.string.system_history_incoming
        SystemCallKind.OUTGOING->R.string.system_history_outgoing
        SystemCallKind.MISSED->R.string.system_history_missed
        SystemCallKind.REJECTED->R.string.system_history_rejected
        SystemCallKind.BLOCKED->R.string.system_history_blocked
        SystemCallKind.ANSWERED_ELSEWHERE->R.string.system_history_elsewhere
        SystemCallKind.OTHER->R.string.sim_audio_unknown
    }

    @Composable private fun SystemHistoryDialog(){
        var query by remember{mutableStateOf("")}
        var kind by remember{mutableStateOf<SystemCallKind?>(null)}
        var privateOnly by remember{mutableStateOf(false)}
        var showKinds by remember{mutableStateOf(false)}
        var linkedOnly by remember{mutableStateOf(false)}
        val preview=historyPreview
        val source=preview?.entries?:systemHistory
        val visible=remember(source,query,kind,privateOnly,linkedOnly,preview,historyDirectory,historyLinkCounts){
            historyDirectory.filter(source,query,kind,privateOnly,
                linkedOnly&&preview==null,historyLinkCounts)
        }
        if(historyLinkTarget!=null)SystemCallRecordingLinkDialog()
        if(unifiedHistory&&preview==null){
            UnifiedHistoryDialog(systemHistory,peerHistory,historyDirectory,historyLinkCounts,
                peerHistoryUnavailable,historyContactsUnavailable,busy,activeHistoryScope,rows,
                peerArchivedCount=peerArchivedCount,peerSaveFailed=peerSaveFailed,onSavePeers=::saveRecentPeerHistory,
                protectedRows=protectedPeerRows,recentRows=recentPeerRows,autoArchive=autoArchivePeers,onAutoArchive=::configurePeerAutoArchive,onRemoveProtected=::removeProtectedPeerHistory,onRemoveRecent=::removeRecentPeerHistory,
                onPeerPlayback={record->closeSystemHistory();openPlayback(record)},
                onPeerTranscript={record->closeSystemHistory();loadTranscript(record)},
                onClearScope={activeHistoryScope=null},
                onManage={activeHistoryScope=null;unifiedHistory=false},
                onLinks={entry->openSystemCallLinks(entry)},
                onDismiss={if(!busy)closeSystemHistory()})
            return
        }
        AlertDialog(onDismissRequest={if(!busy){closeSystemHistory()}},
            title={Text(stringResource(R.string.system_history_title))},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(stringResource(R.string.system_history_notice),style=MaterialTheme.typography.bodySmall)
                    if(preview==null)TextButton(enabled=!busy,onClick={unifiedHistory=true}){Text(stringResource(R.string.unified_history_title))}
                    if(historyContactsUnavailable)Text(stringResource(R.string.system_history_contacts_unavailable),style=MaterialTheme.typography.bodySmall)
                    historyAdded?.let{Text(stringResource(R.string.system_history_added,it))}
                    if(preview!=null){
                        Text(stringResource(R.string.system_history_preview,preview.entries.size,preview.skipped))
                        if(preview.truncated)Text(stringResource(R.string.system_history_truncated))
                        TextButton(enabled=!busy&&preview.entries.isNotEmpty(),onClick={importSystemHistory()}){
                            Text(stringResource(R.string.system_history_save))
                        }
                        if(visible.isNotEmpty()&&visible.size<source.size){
                            TextButton(enabled=!busy,onClick={importSystemHistory(visible)}){
                                Text(stringResource(R.string.system_history_save_filtered,visible.size))
                            }
                        }
                        TextButton(enabled=!busy,onClick={historyPreview=null}){Text(stringResource(R.string.archive_cancel))}
                    }else if(ExperimentalDialer.isHeld(this@ArchiveActivity)){
                        TextButton(enabled=!busy,onClick=::scanSystemHistory){Text(stringResource(R.string.system_history_scan))}
                    }
                    OutlinedTextField(query,{query=it.take(80)},singleLine=true,
                        label={Text(stringResource(R.string.system_history_contact_search))},modifier=Modifier.fillMaxWidth())
                    Box{
                        OutlinedButton(enabled=!busy,onClick={showKinds=true}){
                            Text(stringResource(kind?.let(::historyKindLabel)?:R.string.system_history_all_kinds))
                        }
                        DropdownMenu(expanded=showKinds,onDismissRequest={showKinds=false}){
                            DropdownMenuItem(text={Text(stringResource(R.string.system_history_all_kinds))},
                                onClick={kind=null;showKinds=false})
                            SystemCallKind.values().forEach{item->
                                DropdownMenuItem(text={Text(stringResource(historyKindLabel(item)))},
                                    onClick={kind=item;showKinds=false})
                            }
                        }
                    }
                    Row{
                        Checkbox(checked=privateOnly,onCheckedChange={privateOnly=it},enabled=!busy)
                        Text(stringResource(R.string.system_history_private_only),modifier=Modifier.padding(top=12.dp))
                    }
                    if(preview==null)Row{
                        Checkbox(checked=linkedOnly,onCheckedChange={linkedOnly=it},enabled=!busy)
                        Text(stringResource(R.string.system_history_linked_only),modifier=Modifier.padding(top=12.dp))
                    }
                    Text(stringResource(R.string.system_history_count,visible.size))
                    if(visible.isEmpty())Text(stringResource(R.string.system_history_no_matches))
                    LazyColumn(Modifier.heightIn(max=260.dp)){
                        items(visible,key={"${it.providerId}:${it.startedAtMs}"}){entry->
                            Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                                historyDirectory.name(entry)?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                                Text(entry.number?:stringResource(R.string.managed_call_private))
                                Text(DateFormat.getDateTimeInstance().format(Date(entry.startedAtMs)),style=MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.system_history_row,stringResource(historyKindLabel(entry.kind)),entry.durationSec),style=MaterialTheme.typography.bodySmall)
                                if(preview==null){
                                    val count=historyLinkCounts[SystemCallHistory.key(entry)]?:0
                                    TextButton(enabled=!busy,onClick={openSystemCallLinks(entry)}){
                                        Text(if(count>0)stringResource(R.string.system_history_linked,count)
                                            else stringResource(R.string.system_history_link_recording))
                                    }
                                }
                            }
                        }
                    }
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton={TextButton(enabled=!busy,onClick={closeSystemHistory()}){Text(stringResource(R.string.close))}},
            dismissButton={if(busy)TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}})
    }

    private fun showPending() {
        val active = archive ?: return
        if (busy || !active.isAuthorized()) return
        val stamp = generation
        busy = true
        pendingImportInfo = null
        pendingImportResult = null
        recoveryResult = null
        operation = lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    WRITER.withLock { Triple(active.pendingRecordingIds(),active.interruptedRecordingCount(),active.pendingStorage()) }
                }
                if (stamp == generation && active.isAuthorized()) {
                    pendingRecordingIds = result.first
                    interruptedRecordings = result.second
                    pendingStorage = result.third
                    showPendingRecordings = true
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
            finally { if (stamp == generation) busy = false }
        }
    }

    private fun recoverPending() {
        val active=archive ?: return
        if(busy || !active.isAuthorized())return
        val stamp=generation
        busy=true
        recoveryResult=null
        pendingImportResult=null
        pendingImportInfo=null
        operation=lifecycleScope.launch {
            val job=currentCoroutineContext().job
            try {
                val result=withContext(Dispatchers.IO){
                    WRITER.withLock {
                        active.recoverPendingRecordings { !job.isActive || !active.isAuthorized() }
                    }
                }
                if(stamp==generation && active.isAuthorized())recoveryResult=result
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(stamp==generation)pendingImportResult=R.string.pending_recording_failed}
            finally {
                if(stamp==generation){
                    withContext(NonCancellable){
                        try{
                            val current=withContext(Dispatchers.IO){WRITER.withLock{
                                Triple(active.pendingRecordingIds(),active.interruptedRecordingCount(),active.pendingStorage())
                            }}
                            if(stamp==generation && active.isAuthorized()){
                                pendingRecordingIds=current.first
                                interruptedRecordings=current.second
                                pendingStorage=current.third
                            }
                        }catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
                    }
                    if(stamp==generation)busy=false
                }
            }
        }
    }

    private fun importPending(id:UUID,direction:PcmDirection?) {
        val active = archive ?: return
        if (busy || catalogFailures>0 || !active.isAuthorized() || id !in pendingRecordingIds) return
        val stamp = generation
        busy = true
        pendingImportInfo = null
        pendingImportResult = null
        operation = lifecycleScope.launch {
            val workerJob = currentCoroutineContext().job
            try {
                val result = withContext(Dispatchers.IO) {
                    WRITER.withLock {
                        val cancelled={ !workerJob.isActive || !active.isAuthorized() }
                        if(direction==null) null to active.importPendingBoth(id,cancelled)
                        else active.importPendingRecording(id,direction,cancelled).let{it.first to listOf(it.second)}
                    }
                }
                if (stamp == generation && active.isAuthorized()) {
                    pendingImportInfo = result.first
                    pendingImportResult = when {
                        result.second.any{it is ImportResult.Rejected}->R.string.pending_recording_failed
                        result.second.all{it is ImportResult.Duplicate}->R.string.pending_recording_duplicate
                        direction==null->R.string.pending_recording_both_done
                        else->R.string.pending_recording_added
                    }
                }
            } catch (e: CancellationException) {
                if (stamp == generation) pendingImportResult = R.string.archive_import_stopped
                throw e
            } catch (_: Exception) {
                if (stamp == generation) pendingImportResult = R.string.pending_recording_failed
            } finally {
                if (stamp == generation) {
                    withContext(NonCancellable) {
                        try {
                            val latest = withContext(Dispatchers.IO) { WRITER.withLock { active.list() } }
                            if (stamp == generation && active.isAuthorized()) rows = latest
                        } catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
                    }
                    if (stamp == generation) busy = false
                }
            }
        }
    }

    @Composable private fun PendingRecordingsDialog() {
        AlertDialog(
            onDismissRequest = { if (!busy) showPendingRecordings = false },
            title = { Text(stringResource(R.string.pending_recordings_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.pending_recordings_hint))
                    pendingStorage?.let{
                        val mib=1024.0*1024.0
                        Text(stringResource(R.string.pending_storage_usage,it.completedBytes/mib,it.interruptedBytes/mib,it.freeBytes/mib))
                    }
                    if (interruptedRecordings > 0) {
                        Text(stringResource(R.string.pending_recordings_interrupted,interruptedRecordings))
                        TextButton(enabled=!busy,onClick=::recoverPending){Text(stringResource(R.string.pending_recover))}
                    }
                    recoveryResult?.let{Text(stringResource(R.string.pending_recovery_result,it.recovered,it.retained))}
                    pendingImportResult?.let { Text(stringResource(it)) }
                    pendingImportInfo?.let {
                        Text(stringResource(R.string.pending_recording_summary,it.durationMs/1000,it.localFrames,it.remoteFrames,it.droppedFrames))
                    }
                    if (pendingRecordingIds.isEmpty()) Text(stringResource(R.string.pending_recordings_empty))
                    LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(pendingRecordingIds,key={it.toString()}) { id ->
                            Column {
                                Text(id.toString(),style=MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton(enabled=!busy,onClick={importPending(id,PcmDirection.LOCAL)}) {
                                        Text(stringResource(R.string.pending_recording_local))
                                    }
                                    TextButton(enabled=!busy,onClick={importPending(id,PcmDirection.REMOTE)}) {
                                        Text(stringResource(R.string.pending_recording_remote))
                                    }
                                }
                                TextButton(enabled=!busy,onClick={importPending(id,null)}){
                                    Text(stringResource(R.string.pending_recording_both))
                                }
                            }
                        }
                    }
                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        TextButton(onClick={operation?.cancel()}) { Text(stringResource(R.string.archive_cancel)) }
                    }
                }
            },
            confirmButton = { TextButton(enabled=!busy,onClick={showPendingRecordings=false}) { Text(stringResource(R.string.close)) } }
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun Content() {
        val backgroundRunning by BackgroundAsrCoordinator.active.collectAsState()
        Scaffold(topBar = {
            TopAppBar(title = { Text(stringResource(R.string.archive_open)) }, navigationIcon = {
                TextButton(onClick = { finish() }) { Text(stringResource(R.string.close)) }
            }, actions = {
                TextButton(onClick = ::models, enabled = !busy&&!backgroundRunning) { Text(stringResource(R.string.archive_models)) }
                if (unlocked) TextButton(onClick = { lock() }) { Text(stringResource(R.string.archive_lock)) }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                status?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                BackupControls()
                TextExportControls()
                GenerationControls()
                if (!unlocked) {
                    Text(stringResource(R.string.archive_locked))
                    if(backgroundRunning){
                        Text(stringResource(R.string.archive_asr_background_running))
                        TextButton(onClick={BackgroundAsrCoordinator.revoke()}){Text(stringResource(R.string.archive_cancel_asr))}
                    }
                    Text(stringResource(R.string.archive_timeout))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (choice in ArchiveSettings.OPTIONS) {
                            FilterChip(selected = timeout == choice, enabled = !busy,
                                onClick = { timeout = choice; settings.timeoutMinutes = choice },
                                label = { Text(stringResource(R.string.archive_minutes, choice)) })
                        }
                    }
                    if (passwordMode) {
                        var password by remember { mutableStateOf("") }
                        var repeated by remember { mutableStateOf("") }
                        if (createPassword) Text(stringResource(R.string.archive_password_explain))
                        OutlinedTextField(password, { password = it.take(256) }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.archive_password)) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !busy)
                        if (createPassword) OutlinedTextField(repeated, { repeated = it.take(256) }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.archive_password_repeat)) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !busy)
                        Button(enabled = !busy && password.length >= 8 && (!createPassword || password == repeated),
                            onClick = { val value = password; password = ""; repeated = ""; submitPassword(value) }) {
                            Text(stringResource(if (createPassword) R.string.archive_create_password else R.string.archive_unlock))
                        }
                    } else Button(onClick = ::beginUnlock, enabled = !busy&&!backgroundRunning&&!recoveryAwaiting&&recoveryPermit==null) { Text(stringResource(R.string.archive_unlock)) }
                } else {
                    if (showPendingRecordings) PendingRecordingsDialog()
                    if (showSystemHistory) SystemHistoryDialog()
                    if (storageDialog) StorageDialog()
                    TextButton(enabled=!busy,onClick={showAutoSettings=true}){Text(stringResource(R.string.archive_auto_asr_settings))}
                    if(autoAsr.mode!=AutoAsrPolicy.Mode.MANUAL)autoPowerBlock?.let{reason->
                        Text(stringResource(when(reason){
                            AutoAsrPolicy.PowerBlock.CHARGING->R.string.archive_auto_asr_wait_charging
                            AutoAsrPolicy.PowerBlock.BATTERY->R.string.archive_auto_asr_wait_battery
                            AutoAsrPolicy.PowerBlock.POWER_SAVER->R.string.archive_auto_asr_wait_saver
                            AutoAsrPolicy.PowerBlock.THERMAL->R.string.archive_auto_asr_wait_thermal
                            AutoAsrPolicy.PowerBlock.UNKNOWN->R.string.archive_auto_asr_wait_unknown
                        }),style=MaterialTheme.typography.bodySmall)
                    }
                    if(catalogFailures>0){
                        Text(stringResource(R.string.archive_catalog_partial,catalogFailures),color=MaterialTheme.colorScheme.error)
                    }else if(asrQueueUnavailable){
                        Text(stringResource(R.string.archive_asr_queue_unavailable),color=MaterialTheme.colorScheme.error)
                        TextButton(enabled=!busy,onClick=::retryAsrRecovery){Text(stringResource(R.string.archive_asr_queue_retry))}
                    }
                    TextButton(enabled=!busy,onClick={diagnoseAsr(false)}){Text(stringResource(R.string.archive_asr_diagnostic))}
                    if(showAsrDiagnostic)AlertDialog(onDismissRequest={if(!busy)showAsrDiagnostic=false},
                        title={Text(stringResource(R.string.archive_asr_diagnostic))},
                        text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){
                            if(busy)LinearProgressIndicator(progress={diagnosticProgress/100f},modifier=Modifier.fillMaxWidth())
                            asrDiagnostic?.let{report->
                                Text(stringResource(R.string.archive_asr_diagnostic_records,report.records))
                                if(report.metadataFailures>0)Text(stringResource(R.string.archive_catalog_partial,report.metadataFailures),color=MaterialTheme.colorScheme.error)
                                Text(stringResource(R.string.archive_asr_diagnostic_transcripts,report.transcripts,report.transcriptFailures))
                                Text(stringResource(R.string.archive_asr_diagnostic_intents,report.intents,report.intentFailures))
                                Text(stringResource(when(report.queueState){
                                    ArchiveAsrDiagnostic.QueueState.ABSENT->R.string.archive_asr_diag_absent
                                    ArchiveAsrDiagnostic.QueueState.VALID->R.string.archive_asr_diag_valid
                                    ArchiveAsrDiagnostic.QueueState.UNAVAILABLE->R.string.archive_asr_queue_unavailable
                                }))
                                if(report.fullAudio)Text(stringResource(R.string.archive_asr_diagnostic_audio,report.audioVerified,report.audioFailures))
                                else Text(stringResource(R.string.archive_asr_diag_audio_unchecked))
                                if(catalogFailures==0&&asrQueueUnavailable&&report.queueState==ArchiveAsrDiagnostic.QueueState.UNAVAILABLE)
                                    TextButton(enabled=!busy,onClick={confirmQuarantine=true}){Text(stringResource(R.string.archive_asr_quarantine))}
                            }
                            TextButton(enabled=!busy,onClick={diagnoseAsr(true)}){Text(stringResource(R.string.archive_asr_diagnostic_full))}
                        }},
                        confirmButton={TextButton(enabled=!busy,onClick={showAsrDiagnostic=false}){Text(stringResource(R.string.close))}},
                        dismissButton={if(busy)TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}})
                    if(confirmQuarantine)AlertDialog(onDismissRequest={confirmQuarantine=false},
                        title={Text(stringResource(R.string.archive_asr_quarantine))},
                        text={Text(stringResource(R.string.archive_asr_quarantine_consent))},
                        confirmButton={TextButton(enabled=!busy,onClick={confirmQuarantine=false;quarantineAsrQueue()}){Text(stringResource(R.string.archive_asr_quarantine))}},
                        dismissButton={TextButton(onClick={confirmQuarantine=false}){Text(stringResource(R.string.close))}})
                    if(autoQueueWarning&&!asrQueueUnavailable)Text(stringResource(R.string.archive_auto_asr_deferred),style=MaterialTheme.typography.bodySmall)
                    if(showAutoSettings)AlertDialog(onDismissRequest={showAutoSettings=false},
                        title={Text(stringResource(R.string.archive_auto_asr_settings))},
                        text={Column(Modifier.verticalScroll(rememberScrollState())){
                            Text(stringResource(R.string.archive_auto_asr_notice))
                            for(mode in AutoAsrPolicy.Mode.entries)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                RadioButton(selected=autoAsr.mode==mode,enabled=!busy,onClick={updateAutoAsr(autoAsr.copy(mode=mode))})
                                Text(stringResource(when(mode){
                                    AutoAsrPolicy.Mode.MANUAL->R.string.archive_auto_asr_manual
                                    AutoAsrPolicy.Mode.AFTER_IMPORT->R.string.archive_auto_asr_after
                                    AutoAsrPolicy.Mode.SCHEDULED->R.string.archive_auto_asr_scheduled
                                }))
                            }
                            if(autoAsr.mode==AutoAsrPolicy.Mode.SCHEDULED)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                TextButton(enabled=!busy,onClick={updateAutoAsr(autoAsr.copy(hour=(autoAsr.hour+23)%24))}){Text("−")}
                                Text(stringResource(R.string.archive_auto_asr_hour,autoAsr.hour))
                                TextButton(enabled=!busy,onClick={updateAutoAsr(autoAsr.copy(hour=(autoAsr.hour+1)%24))}){Text("+")}
                            }
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Checkbox(checked=autoAsr.chargingOnly,enabled=!busy,onCheckedChange={updateAutoAsr(autoAsr.copy(chargingOnly=it))})
                                Text(stringResource(R.string.archive_auto_asr_charging))
                            }
                            if(autoAsr.mode==AutoAsrPolicy.Mode.SCHEDULED){
                                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                    Checkbox(checked=asrReminderEnabled,enabled=!busy,onCheckedChange=::toggleAsrReminder)
                                    Text(stringResource(R.string.archive_asr_schedule_reminder))
                                }
                                Text(stringResource(R.string.archive_asr_schedule_reminder_note),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(stringResource(R.string.archive_auto_asr_min_battery))
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                for(value in AutoAsrPolicy.BATTERY_OPTIONS)FilterChip(
                                    selected=autoAsr.minimumBattery==value,enabled=!busy,
                                    onClick={updateAutoAsr(autoAsr.copy(minimumBattery=value))},
                                    label={Text("$value%")})
                            }
                        }},
                        confirmButton={TextButton(onClick={showAutoSettings=false;maybeAutoAsr()}){Text(stringResource(R.string.close))}})
                    val queueNames=remember(rows){rows.associateBy{it.id}}
                    pendingQueue?.let { q ->
                        Text(stringResource(R.string.archive_queue_progress,q.completed,q.ids.size))
                        Text(stringResource(R.string.archive_queue_counts,q.recognized,q.existing,q.skipped,q.unclassified))
                        q.currentId?.let{id->
                            Text(stringResource(R.string.archive_queue_current,queueNames[id]?.displayName
                                ?:stringResource(R.string.archive_queue_missing)),maxLines=1)
                        }
                        LinearProgressIndicator(progress = { q.completed.toFloat()/q.ids.size }, modifier = Modifier.fillMaxWidth())
                        if (!busy) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { runBatch() }) { Text(stringResource(R.string.archive_queue_resume)) }
                            TextButton(enabled=q.remaining>0,onClick = { confirmSkip=q }) { Text(stringResource(R.string.archive_queue_skip)) }
                            TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.archive_queue_clear)) }
                        }
                        if(!busy&&q.remaining>0)OutlinedButton(onClick={confirmBackgroundAsr=q}){
                            Text(stringResource(R.string.archive_asr_background_start))
                        }
                    }
                    confirmBackgroundAsr?.let{q->
                        AlertDialog(onDismissRequest={confirmBackgroundAsr=null},
                            title={Text(stringResource(R.string.archive_asr_background_start))},
                            text={Text(stringResource(R.string.archive_asr_background_consent))},
                            confirmButton={TextButton(enabled=!busy,onClick={confirmBackgroundAsr=null;startBackgroundAsr(q)}){
                                Text(stringResource(R.string.archive_asr_background_start))
                            }},
                            dismissButton={TextButton(onClick={confirmBackgroundAsr=null}){Text(stringResource(R.string.close))}})
                    }
                    finishedQueue?.takeIf{pendingQueue==null}?.let{q->
                        Text(stringResource(R.string.archive_queue_finished))
                        Text(stringResource(R.string.archive_queue_counts,q.recognized,q.existing,q.skipped,q.unclassified))
                        TextButton(onClick={finishedQueue=null}){Text(stringResource(R.string.close))}
                    }
                    confirmSkip?.let{q->
                        AlertDialog(onDismissRequest={confirmSkip=null},
                            title={Text(stringResource(R.string.archive_queue_skip))},
                            text={Text(stringResource(R.string.archive_queue_skip_confirm))},
                            confirmButton={TextButton(enabled=!busy,onClick={confirmSkip=null;changeQueue(true,q)}){Text(stringResource(R.string.archive_queue_skip))}},
                            dismissButton={TextButton(onClick={confirmSkip=null}){Text(stringResource(R.string.close))}})
                    }
                    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
                        title = { Text(stringResource(R.string.archive_queue_clear)) },
                        text = { Text(stringResource(R.string.archive_queue_clear_confirm)) },
                        confirmButton = { TextButton(onClick = { confirmClear = false; changeQueue(false) }) { Text(stringResource(R.string.archive_queue_clear)) } },
                        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.close)) } })
                    if (transcribing) {
                        Text(stringResource(R.string.archive_asr_progress,asrSegments))
                        TextButton(onClick = { operation?.cancel() }) { Text(stringResource(R.string.archive_cancel_asr)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !taskMode && !searchMode && selectedTranscript == null, enabled = !busy,
                            onClick = { taskMode = false; searchMode = false; selectedTranscript = null; hits = emptyList(); searched = false },
                            label = { Text(stringResource(R.string.archive_recordings)) })
                        FilterChip(selected = searchMode, enabled = !busy,
                            onClick = { taskMode = false; searchMode = true; selectedTranscript = null; hits = emptyList(); searched = false },
                            label = { Text(stringResource(R.string.archive_text_search)) })
                        FilterChip(selected = taskMode,enabled = !busy,onClick = ::showTasks,label = { Text(stringResource(R.string.archive_tasks)) })
                    }
                    if (!taskMode && !searchMode && selectedTranscript == null && playingRecord == null && !transcribing) {
                    Text(stringResource(R.string.archive_hint))
                    storageUsage?.let{usage->
                        val warning=storageThresholds.evaluate(usage)
                        if(warning.archiveHigh)Text(stringResource(R.string.storage_warning_archive_high),color=MaterialTheme.colorScheme.error)
                        if(warning.freeLow)Text(stringResource(R.string.storage_warning_free_low),color=MaterialTheme.colorScheme.error)
                    }
                    OutlinedButton(onClick={refreshStorage(true)},enabled=!busy){Text(stringResource(R.string.storage_warning_title))}
                    OutlinedButton(onClick=::openSystemHistory,enabled=!busy){Text(stringResource(if(requestedHistoryScope!=null)R.string.contact_history_title else R.string.unified_history_title))}
                    OutlinedButton(onClick=::showPending,enabled=!busy) { Text(stringResource(R.string.pending_recordings_title)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = ::chooseFolder, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.archive_choose_folder))
                        }
                        Button(onClick = {scan()}, enabled = !busy && hasFolder && catalogFailures==0, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.archive_scan))
                        }
                    }
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Checkbox(checked=autoImportOnUnlock,enabled=!busy&&hasFolder&&catalogFailures==0,onCheckedChange={enabled->
                            if(enabled)confirmAutoImport=true else{
                                settings.autoImportOnUnlock=false
                                autoImportOnUnlock=false
                            }
                        })
                        Text(stringResource(R.string.archive_auto_import))
                    }
                    if(confirmAutoImport)AlertDialog(onDismissRequest={confirmAutoImport=false},
                        title={Text(stringResource(R.string.archive_auto_import))},
                        text={Text(stringResource(R.string.archive_auto_import_consent))},
                        confirmButton={TextButton(enabled=!busy&&hasFolder,onClick={
                            confirmAutoImport=false;settings.autoImportOnUnlock=true;autoImportOnUnlock=true
                        }){Text(stringResource(R.string.archive_task_save))}},
                        dismissButton={TextButton(onClick={confirmAutoImport=false}){Text(stringResource(R.string.close))}})
                    if(scanning)OutlinedButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}
                    preview?.let { files ->
                        Text(stringResource(R.string.archive_preview, files.size))
                        if (importing) OutlinedButton(onClick = { operation?.cancel() }) { Text(stringResource(R.string.archive_cancel)) }
                        else Button(onClick = ::importBatch, enabled = !busy && catalogFailures==0 && files.isNotEmpty()) { Text(stringResource(R.string.archive_import)) }
                    }
                    progress?.let { p ->
                        LinearProgressIndicator(progress = { if (p.total == 0) 0f else p.processed.toFloat()/p.total }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.archive_progress, p.processed,p.total,p.added,p.duplicates,p.rejected,p.failed))
                    }
                    Text(stringResource(R.string.archive_count, rows.size))
                    }
                    playingRecord?.let { record ->
                        Text(record.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else {
                            var dragging by remember(record.id) { mutableStateOf<Float?>(null) }
                            Slider(value = dragging ?: positionMs.toFloat(),
                                onValueChange = { dragging = it },
                                onValueChangeFinished = { dragging?.let { seekPlayback(it.toInt()) }; dragging = null },
                                valueRange = 0f..durationMs.coerceAtLeast(1).toFloat())
                            Text(stringResource(R.string.archive_position, formatTime(positionMs),formatTime(durationMs)))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Button(onClick = ::togglePlayback) { Text(stringResource(if (playing) R.string.archive_pause else R.string.archive_play)) }
                                TextButton(onClick = { seekPlayback(positionMs-15_000) }) { Text("−15s") }
                                TextButton(onClick = { seekPlayback(positionMs+15_000) }) { Text("+15s") }
                                TextButton(onClick = ::nextSpeed, enabled = playing) { Text("${speed}×") }
                            }
                        }
                        TextButton(onClick = ::closePlayer) { Text(stringResource(R.string.archive_stop_playback)) }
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
                    val selected = selectedTranscript
                    if (taskMode) {
                        var taskQuery by remember { mutableStateOf("") }
                        var includeDone by remember { mutableStateOf(false) }
                        var taskSort by remember { mutableStateOf(TaskSort.DUE) }
                        Row {
                            Checkbox(checked=remindersEnabled,enabled=!busy,onCheckedChange={if(it) confirmReminders=true else toggleReminders(false)})
                            Text(stringResource(R.string.archive_reminder_enable),modifier=Modifier.padding(top=12.dp))
                        }
                        if(confirmReminders) AlertDialog(onDismissRequest={confirmReminders=false},
                            title={Text(stringResource(R.string.archive_reminder_enable))},text={Text(stringResource(R.string.archive_reminder_consent))},
                            confirmButton={TextButton(onClick={confirmReminders=false;toggleReminders(true)}){Text(stringResource(R.string.archive_task_save))}},
                            dismissButton={TextButton(onClick={confirmReminders=false}){Text(stringResource(R.string.close))}})
                        OutlinedTextField(taskQuery,{taskQuery=it.take(256)},Modifier.fillMaxWidth(),singleLine=true,
                            label={ Text(stringResource(R.string.archive_search)) })
                        FilterChip(selected=includeDone,onClick={includeDone=!includeDone},label={Text(stringResource(R.string.archive_tasks_done))})
                        Button(enabled=!busy,onClick={
                            privateEditor=PrivateEditorRequest(Task(UUID.randomUUID().toString(),""),CallTaskKind.TASK)
                        }) { Text(stringResource(R.string.archive_task_new)) }
                        PrivateChoice(stringResource(R.string.archive_task_sort),taskSort,TaskSort.entries.toList(),
                            {stringResource(taskSortRes(it))}) {taskSort=it}
                        val visible=remember(taskLedger,taskQuery,includeDone,taskSort) { taskLedger.search(taskQuery,includeDone,taskSort) }
                        val markCounts=remember(taskLedger) { taskLedger.marks.groupingBy { it.taskId }.eachCount() }
                        if (visible.isEmpty()) Text(stringResource(R.string.archive_tasks_empty))
                        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            items(visible,key={it.task.id}) { row ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(row.task.title)
                                        Text(stringResource(kindLabel(row.kind)),style=MaterialTheme.typography.bodySmall)
                                        if(row.task.note.isNotBlank()) Text(row.task.note,maxLines=3)
                                        row.task.date?.let { date -> Text(date.toString()+(row.task.time?.let { " · " + it.toString() } ?: ""),
                                            color=if(!row.task.done && date<LocalDate.now()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                                        if(row.task.permanent) Text(stringResource(R.string.archive_task_marks,markCounts[row.task.id] ?: 0))
                                        taskLedger.plannedReminder(row,java.time.ZoneId.systemDefault(),java.time.Instant.now())?.let {
                                            Text(stringResource(R.string.archive_task_planned,java.text.DateFormat.getDateTimeInstance().format(Date(it.at.toEpochMilli()))),style=MaterialTheme.typography.bodySmall)
                                        }
                                        Row {
                                            TextButton(enabled=!busy,onClick={
                                                taskWork { if (row.task.done) it.reopenTask(row.task.id) else it.completeTask(row.task.id,LocalDate.now(),System.currentTimeMillis()) }
                                            }) { Text(stringResource(if (row.task.done) R.string.archive_task_reopen else R.string.archive_task_complete)) }
                                            TextButton(enabled=!busy,onClick={privateEditor=PrivateEditorRequest(row.task,row.kind,existing=true)}) { Text(stringResource(R.string.archive_task_edit)) }
                                            TextButton(enabled=!busy,onClick={removeTaskId=row.task.id}) { Text(stringResource(R.string.archive_task_remove)) }
                                        }
                                        row.evidence?.let { evidence ->
                                            TextButton(enabled=!busy,onClick={checkTaskEvidence(row.task.id)}){Text(stringResource(R.string.archive_evidence_check))}
                                            rows.firstOrNull { it.id==evidence.recordingId }?.let { record ->
                                                TextButton(enabled=!busy,onClick={playAt(record,evidence.startMs)}) {
                                                    Text(formatTime(evidence.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())+" · "+stringResource(R.string.archive_play))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        evidenceReview?.let{review->
                            AlertDialog(onDismissRequest={evidenceReview=null},title={Text(stringResource(R.string.archive_evidence_check))},
                                text={Column(Modifier.verticalScroll(rememberScrollState())){
                                    Text(stringResource(when(review.status){
                                        TaskEvidenceStatus.CURRENT->R.string.archive_evidence_current
                                        TaskEvidenceStatus.CHANGED->R.string.archive_evidence_changed
                                        TaskEvidenceStatus.MISSING->R.string.archive_evidence_missing
                                        TaskEvidenceStatus.LEGACY->R.string.archive_evidence_legacy
                                        TaskEvidenceStatus.AMBIGUOUS->R.string.archive_evidence_ambiguous
                                        TaskEvidenceStatus.UNAVAILABLE->R.string.archive_evidence_unavailable
                                    }))
                                    review.quote?.let{Text(it)}
                                }},confirmButton={TextButton(onClick={evidenceReview=null}){Text(stringResource(R.string.close))}})
                        }
                        removeTaskId?.let { id ->
                            AlertDialog(onDismissRequest={removeTaskId=null},
                                title={Text(stringResource(R.string.archive_task_remove))},
                                text={Text(stringResource(R.string.archive_task_remove_confirm))},
                                confirmButton={TextButton(onClick={removeTaskId=null;taskWork { it.removeTask(id) }}) {Text(stringResource(R.string.archive_task_remove))}},
                                dismissButton={TextButton(onClick={removeTaskId=null}) {Text(stringResource(R.string.close))}})
                        }
                    } else if (selected != null) {
                        val (record, transcript) = selected
                        Text(record.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        var normalize by remember(record.id){mutableStateOf(false)}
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
                            val p=report.performance
                            Text(stringResource(R.string.archive_asr_timing,report.setupNanos/1e9,p.processingSeconds,p.audioSeconds),
                                style=MaterialTheme.typography.bodySmall)
                            p.realTimeFactor?.let{rtf->
                                Text(stringResource(R.string.archive_asr_rtf,rtf),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(stringResource(if(report.diarized)R.string.archive_asr_timing_speaker else R.string.archive_asr_timing_plain),
                                style=MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { if(transcript?.originalTexts?.isNotEmpty()==true)confirmRetranscribe=true else transcribe(record,normalize=normalize) }, enabled = !busy) {
                            Text(stringResource(if (transcript == null) R.string.archive_transcribe else R.string.archive_retranscribe))
                        }
                        if(confirmRetranscribe)AlertDialog(onDismissRequest={confirmRetranscribe=false},
                            title={Text(stringResource(R.string.archive_retranscribe))},text={Text(stringResource(R.string.archive_text_retranscribe_warning))},
                            confirmButton={TextButton(enabled=!busy,onClick={confirmRetranscribe=false;transcribe(record,normalize=normalize)}){Text(stringResource(R.string.archive_retranscribe))}},
                            dismissButton={TextButton(onClick={confirmRetranscribe=false}){Text(stringResource(R.string.archive_cancel))}})
                        if(speakerAvailable) Button(enabled=!busy,onClick={confirmDiarization=true}) { Text(stringResource(R.string.archive_diarize)) }
                        if(confirmDiarization) AlertDialog(onDismissRequest={confirmDiarization=false},
                            title={Text(stringResource(R.string.archive_diarize))},text={Column{Text(stringResource(R.string.archive_diarize_confirm));if(transcript?.originalTexts?.isNotEmpty()==true)Text(stringResource(R.string.archive_text_retranscribe_warning))}},
                            confirmButton={TextButton(onClick={confirmDiarization=false;transcribe(record,true,normalize)}){Text(stringResource(R.string.archive_diarize))}},
                            dismissButton={TextButton(onClick={confirmDiarization=false}){Text(stringResource(R.string.close))}})
                        if (transcript == null) Text(stringResource(R.string.archive_transcript_missing))
                        else {
                            Text(transcript.model.id,style = MaterialTheme.typography.bodySmall)
                            var exportMenu by remember(record.id){mutableStateOf(false)}
                            Box{
                                TextButton(enabled=!busy,onClick={exportMenu=true}){Text(stringResource(R.string.archive_text_export))}
                                DropdownMenu(expanded=exportMenu,onDismissRequest={exportMenu=false}){
                                    TranscriptExportFormat.entries.forEach{format->DropdownMenuItem(text={Text(format.extension.uppercase(java.util.Locale.ROOT))},onClick={exportMenu=false;chooseTextExport(record,format)})}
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
                            textEdit?.let{(index,segment)->
                                key(record.id,index,segment){
                                    var draft by remember{mutableStateOf(segment.text)}
                                    val original=transcript.originalTexts[index]
                                    AlertDialog(onDismissRequest={textEdit=null},title={Text(stringResource(R.string.archive_text_edit))},
                                        text={Column(Modifier.verticalScroll(rememberScrollState())){
                                            Text(stringResource(R.string.archive_text_edit_notice),style=MaterialTheme.typography.bodySmall)
                                            original?.let{Text(stringResource(R.string.archive_text_original,it),style=MaterialTheme.typography.bodySmall)}
                                            OutlinedTextField(draft,{draft=it.take(TranscriptCorrections.MAX_TEXT_BYTES)},Modifier.fillMaxWidth(),
                                                label={Text(stringResource(R.string.archive_text_edit))},minLines=3,maxLines=8,
                                                isError=!TranscriptCorrections.validText(draft))
                                            if(original!=null)TextButton(enabled=!busy,onClick={draft=original}){
                                                Text(stringResource(R.string.archive_text_restore))
                                            }
                                        }},confirmButton={TextButton(enabled=!busy&&draft!=segment.text&&TranscriptCorrections.validText(draft),onClick={
                                            textEdit=null;correctTranscript(record,index,segment,draft)
                                        }){Text(stringResource(R.string.archive_text_save))}},
                                        dismissButton={TextButton(onClick={textEdit=null}){Text(stringResource(R.string.archive_cancel))}})
                                }
                            }
                            speakerEdit?.let { (index,segment) ->
                                AlertDialog(onDismissRequest={speakerEdit=null},title={Text(stringResource(R.string.archive_speaker_edit))},
                                    text={Column { PrivateChoice(stringResource(R.string.archive_speaker_edit),SpeakerLabels.number(segment.speaker) ?: 0,(0..SpeakerLabels.MAX_SPEAKERS).toList(),
                                        { if(it==0) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,it) }) { number ->
                                        speakerEdit=null;changeSpeaker(record,index,segment,number.takeIf{it>0})
                                    } }},confirmButton={TextButton(onClick={speakerEdit=null}){Text(stringResource(R.string.close))}})
                            }
                            TextButton(enabled=!busy,onClick={analyzeConversation(record)}){Text(stringResource(R.string.archive_notes_title))}
                            TextButton(enabled=!busy,onClick={clearQuestion();questionOpen=true}){Text(stringResource(R.string.archive_question_title))}
                            if(questionOpen)ConversationQuestionDialog(questionReport,analysisRunning,questionFailed,
                                onQuery={askConversation(record,it)},onClear={questionReport=null;questionFailed=false},
                                onCancel={operation?.cancel()},onPlay={ms->clearQuestion();playAt(record,ms)},onDismiss=::clearQuestion)
                            TextButton(enabled=!busy,onClick={clearQuestion();relatedOpen=true}){Text(stringResource(R.string.archive_related_title))}
                            if(relatedOpen)RelatedConversationsDialog(relatedReport,analysisRunning,relatedFailed,
                                onSearch={findRelated(record,it)},onClear={relatedReport=null;relatedFailed=false},onCancel={operation?.cancel()},
                                onPlay={id,ms->navigateRelated(id,ms)},onOpen={id->navigateRelated(id,null)},onDismiss=::clearQuestion)
                            if(analysisRunning)TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel))}
                            conversationNotes?.takeIf{it.recordingId==record.id}?.let{report->
                                ConversationNotesDialog(report,onPlay={ms->conversationNotes=null;playAt(record,ms)},onDismiss={conversationNotes=null})
                            }
                            Button(enabled=!busy,onClick={findTaskSuggestions(record)}) { Text(stringResource(R.string.archive_suggest_tasks)) }
                            val suggestions=suggestionBatch?.takeIf{suggestionRecord==record.id}
                            if(suggestions!=null) {
                                Text(stringResource(R.string.archive_suggestion_notice),style=MaterialTheme.typography.bodySmall)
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
                            LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if(suggestions!=null) items(suggestions.items,key={it.proposal.id.toString()}) { candidate ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(10.dp)) {
                                            Text(stringResource(kindLabel(candidate.proposal.kind)),style=MaterialTheme.typography.titleSmall)
                                            Text(candidate.quote)
                                            TextButton(enabled=!busy,onClick={playAt(record,candidate.proposal.evidence.startMs)}) {
                                                Text(formatTime(candidate.proposal.evidence.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())+" · "+stringResource(R.string.archive_play))
                                            }
                                            Row {
                                                TextButton(enabled=!busy,onClick={taskProposal=candidate.proposal}) { Text(stringResource(R.string.archive_suggestion_review)) }
                                                TextButton(enabled=!busy,onClick={suggestionBatch=suggestionBatch?.let{it.copy(items=it.items.filterNot{row->row.proposal.id==candidate.proposal.id})}}) { Text(stringResource(R.string.archive_suggestion_dismiss)) }
                                            }
                                        }
                                    }
                                }
                                if(suggestions==null) items(visibleSegments,key={it}) { index ->
                                    val segment=transcript.segments[index]
                                    Column {
                                        TextButton(enabled = !busy,onClick = { playAt(record,segment.startMs) }) {
                                            Text(formatTime(segment.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) + " · " + segment.text)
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
                        var textQuery by remember { mutableStateOf("") }
                        var fileQuery by remember { mutableStateOf("") }
                        var phraseOnly by remember { mutableStateOf(false) }
                        var speakerFilter by remember { mutableIntStateOf(0) }
                        OutlinedTextField(textQuery,{ textQuery = it.take(512); hits = emptyList(); searched = false },Modifier.fillMaxWidth(),
                            singleLine = true,enabled = !busy,label = { Text(stringResource(R.string.archive_text_search)) })
                        OutlinedTextField(fileQuery,{ fileQuery = it.take(256); hits = emptyList(); searched = false },Modifier.fillMaxWidth(),
                            singleLine = true,enabled = !busy,label = { Text(stringResource(R.string.archive_search_file_filter)) })
                        FilterChip(selected = phraseOnly,enabled = !busy,onClick = { phraseOnly = !phraseOnly; hits = emptyList(); searched = false },
                            label = { Text(stringResource(R.string.archive_search_exact_phrase)) })
                        PrivateChoice(stringResource(R.string.archive_speaker_filter),speakerFilter,(-1..SpeakerLabels.MAX_SPEAKERS).toList(),
                            { if(it==0) stringResource(R.string.archive_speaker_all) else if(it<0) stringResource(R.string.archive_speaker_unknown) else stringResource(R.string.archive_speaker_number,it) }) {
                            if(!busy){speakerFilter=it;hits=emptyList();searched=false}
                        }
                        Button(onClick = { searchTranscripts(textQuery,phraseOnly,fileQuery,speakerFilter) },enabled = !busy && textQuery.isNotBlank()) {
                            Text(stringResource(R.string.archive_find))
                        }
                        if(searched&&(searchMetadataFailures>0||searchTranscriptFailures>0))Text(stringResource(R.string.archive_search_partial,searchMetadataFailures,searchTranscriptFailures),color=MaterialTheme.colorScheme.error)
                        if (searched && hits.isEmpty()) Text(stringResource(R.string.archive_no_hits))
                        val byId = remember(rows) { rows.associateBy { it.id } }
                        LazyColumn(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(hits) { hit ->
                                val record = byId[hit.recordingId]
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(record?.displayName.orEmpty(),style = MaterialTheme.typography.titleSmall)
                                        SpeakerLabels.number(hit.speaker)?.let { Text(stringResource(R.string.archive_speaker_number,it),style=MaterialTheme.typography.bodySmall) }
                                        Text(hit.text)
                                        TextButton(enabled = !busy && record != null,onClick = { record?.let { playAt(it,hit.startMs) } }) {
                                            Text(formatTime(hit.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) + " · " + stringResource(R.string.archive_play))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                    var query by remember { mutableStateOf("") }
                    OutlinedTextField(query, { query = it.take(256) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(stringResource(R.string.archive_search)) })
                    val filtered = remember(rows, query) { ArchiveCatalog.filter(rows, query) }
                    if (!asrQueueUnavailable && pendingQueue == null && filtered.isNotEmpty()) {
                        Button(enabled = !busy && filtered.size <= PendingAsrQueue.MAX_RECORDS,
                            onClick = { confirmBatch = filtered.map { it.id } }) { Text(stringResource(R.string.archive_batch_transcribe,filtered.size)) }
                    }
                    confirmBatch?.let { ids ->
                        AlertDialog(onDismissRequest = { confirmBatch = null },
                            title = { Text(stringResource(R.string.archive_batch_transcribe,ids.size)) },
                            text = { Text(stringResource(R.string.archive_batch_confirm)) },
                            confirmButton = { TextButton(onClick = { confirmBatch = null; runBatch(ids) }) { Text(stringResource(R.string.archive_transcribe)) } },
                            dismissButton = { TextButton(onClick = { confirmBatch = null }) { Text(stringResource(R.string.close)) } })
                    }
                    if (filtered.isEmpty()) Text(stringResource(R.string.archive_empty))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.id.toString() }) { record ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(record.displayName, style = MaterialTheme.typography.bodyLarge)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { openPlayback(record) }, enabled = !busy) { Text(stringResource(R.string.archive_play)) }
                                        TextButton(onClick = { loadTranscript(record) }, enabled = !busy) { Text(stringResource(R.string.archive_transcript)) }
                                    }
                                    Text(stringResource(R.string.archive_size,
                                        android.text.format.Formatter.formatShortFileSize(this@ArchiveActivity, record.byteCount),
                                        DateFormat.getDateTimeInstance().format(Date(record.sourceModifiedAtMs ?: record.importedAtMs))),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    private fun kindLabel(kind: CallTaskKind): Int = when(kind) {
        CallTaskKind.TASK -> R.string.archive_task_kind_task
        CallTaskKind.PROMISE -> R.string.archive_task_kind_promise
        CallTaskKind.AGREEMENT -> R.string.archive_task_kind_agreement
    }

    private fun formatTime(ms: Int): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return "%d:%02d".format(java.util.Locale.ROOT,seconds/60,seconds%60)
    }

    companion object { internal val WRITER = Mutex() }
}
