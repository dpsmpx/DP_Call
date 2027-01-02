// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.Icons
import com.dpsmpx.dpcall.ui.components.SectionLink
import com.dpsmpx.dpcall.ui.components.PageTitle
import com.dpsmpx.dpcall.ui.components.Disclosure
import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.platform.VoskModelRepository
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.*

/** Public model files only; no access to the private call archive. */
class AsrModelsActivity : ComponentActivity() {
    private lateinit var repository: VoskModelRepository
    private var job: Job? = null
    private var busy by mutableStateOf(false)
    private var installed by mutableStateOf(false)
    private var speakerSpec by mutableStateOf<com.dpsmpx.dpcall.archive.AsrModel?>(null)
    private var speakerInstalled by mutableStateOf(false)
    private var confirmSpeakerRemove by mutableStateOf(false)
    private var confirmSpeakerDownload by mutableStateOf(false)
    private var confirmSpeakerDiscard by mutableStateOf(false)
    private var speakerPartial by mutableLongStateOf(0L)
    private var activeBytes by mutableLongStateOf(VoskModelRepository.SMALL_RU.bytes)
    private var progress by mutableLongStateOf(0L)
    private var status by mutableStateOf<String?>(null)
    private var confirmRemove by mutableStateOf(false)
    private var confirmDownload by mutableStateOf(false)
    private var partial by mutableLongStateOf(0L)
    private var cacheBytes by mutableLongStateOf(0L)
    private var confirmCacheClear by mutableStateOf(false)
    private var confirmDiscard by mutableStateOf(false)
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) install(uri)
    }
    private val speakerPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null&&!busy)installSpeaker(uri)}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repository = VoskModelRepository(this)
        setContent { DPCallTheme { Content() } }
        verify()
    }
    override fun onStop() {
        job?.cancel()
        super.onStop()
    }
    private fun work(action: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        busy = true
        status = null
        progress = 0L
        activeBytes=VoskModelRepository.SMALL_RU.bytes
        job = lifecycleScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = modelError(e, R.string.archive_model_error) }
            finally {
                withContext(NonCancellable) {
                    runCatching { withContext(Dispatchers.IO) { Triple(repository.partialBytes(),repository.speakerPartialBytes(),repository.unpackedBytes()) } }
                        .getOrNull()?.let { partial = it.first; speakerPartial = it.second;cacheBytes=it.third }
                }
                busy = false
            }
        }
    }
    private fun verify() = work {
        val worker = currentCoroutineContext().job
        val state=withContext(Dispatchers.IO){Triple(repository.verified{!worker.isActive},repository.speakerSpec(),repository.speakerVerified{!worker.isActive})}
        installed=state.first;speakerSpec=state.second;speakerInstalled=state.third
    }
    private fun install(uri: Uri) = work {
        val worker = currentCoroutineContext().job
        withContext(Dispatchers.IO) {
            repository.install({ contentResolver.openInputStream(uri) ?: error("Model unavailable") },
                { !worker.isActive }, { bytes -> runOnUiThread { if (worker.isActive) progress = bytes } })
        }
        installed = true
        status = getString(R.string.archive_model_installed)
    }
    private fun installSpeaker(uri:Uri)=work {
        activeBytes=requireNotNull(speakerSpec).bytes
        val worker=currentCoroutineContext().job
        withContext(Dispatchers.IO){repository.installSpeaker({contentResolver.openInputStream(uri) ?: error("Model unavailable")},
            {!worker.isActive},{bytes->runOnUiThread{if(worker.isActive)progress=bytes}})}
        speakerInstalled=true;status=getString(R.string.archive_model_installed)
    }
    private fun removeSpeaker()=work {withContext(Dispatchers.IO){repository.removeSpeaker()};speakerInstalled=false}
    private fun downloadSpeaker()=work {
        activeBytes=requireNotNull(speakerSpec).bytes
        val worker=currentCoroutineContext().job
        withContext(Dispatchers.IO){repository.downloadSpeaker(
            {!worker.isActive},{bytes->runOnUiThread{if(worker.isActive)progress=bytes}})}
        speakerInstalled=true;status=getString(R.string.archive_model_installed)
    }
    private fun discardSpeaker()=work {withContext(Dispatchers.IO){repository.discardSpeakerPartial()};speakerPartial=0L}
    private fun download() = work {
        val worker = currentCoroutineContext().job
        withContext(Dispatchers.IO) {
            repository.download({ !worker.isActive }, { bytes -> runOnUiThread { if (worker.isActive) progress = bytes } })
        }
        installed = true
        status = getString(R.string.archive_model_installed)
    }
    private fun clearCache()=work{withContext(Dispatchers.IO){repository.clearUnpackedCache()}}
    private fun discard() = work { withContext(Dispatchers.IO) { repository.discardPartial() }; partial = 0L }
    private fun remove() = work {
        withContext(Dispatchers.IO) { repository.remove() }
        installed = false
    }
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun Content() {
        Scaffold(topBar = { PageTitle(stringResource(R.string.ui_speech)) { finish() } }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!busy) SectionLink(stringResource(R.string.ui_summary), Icons.AutoMirrored.Filled.Article) {
                    startActivity(Intent(this@AsrModelsActivity, LocalLlmModelsActivity::class.java))
                }
                Text(stringResource(R.string.ui_russian), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.archive_model_description), style = MaterialTheme.typography.bodySmall)
                if(confirmCacheClear)DpDialog(onDismissRequest={confirmCacheClear=false},
                    title={Text(stringResource(R.string.archive_model_cache_clear))},
                    text={Text(stringResource(R.string.archive_model_cache_note))},
                    confirmButton={TextButton(onClick={confirmCacheClear=false;clearCache()}){Text(stringResource(R.string.archive_model_cache_clear))}},
                    dismissButton={TextButton(onClick={confirmCacheClear=false}){Text(stringResource(R.string.close))}})
                Text(if (installed) stringResource(R.string.archive_model_installed) else stringResource(R.string.archive_model_missing))
                if (busy) {
                    LinearProgressIndicator(progress = { (progress.toFloat()/activeBytes).coerceIn(0f,1f) },modifier = Modifier.fillMaxWidth())
                    if (progress > 0) Text(stringResource(R.string.model_bytes_progress,
                        android.text.format.Formatter.formatShortFileSize(this@AsrModelsActivity,progress),
                        android.text.format.Formatter.formatShortFileSize(this@AsrModelsActivity,activeBytes)))
                    TextButton(onClick = { job?.cancel() }) { Text(stringResource(R.string.archive_cancel_asr)) }
                }
                status?.let { Text(it) }
                if (partial > 0 && !installed) {
                    Text(stringResource(R.string.archive_model_partial,android.text.format.Formatter.formatShortFileSize(this@AsrModelsActivity,partial)))
                    TextButton(enabled = !busy,onClick = { confirmDiscard = true }) { Text(stringResource(R.string.archive_model_discard_partial)) }
                }
                if (confirmDiscard) DpDialog(onDismissRequest = { confirmDiscard = false },
                    title = { Text(stringResource(R.string.archive_model_discard_partial)) },
                    text = { Text(stringResource(R.string.archive_model_discard_confirm)) },
                    confirmButton = { TextButton(onClick = { confirmDiscard = false; discard() }) { Text(stringResource(R.string.archive_model_discard_partial)) } },
                    dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.close)) } })
                if (!installed) Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { confirmDownload = true }) { Text(stringResource(if (partial > 0) R.string.archive_model_resume else R.string.archive_model_direct_download)) }
                if (confirmDownload) DpDialog(onDismissRequest = { confirmDownload = false },
                    title = { Text(stringResource(R.string.archive_model_direct_download)) },
                    text = { Text(stringResource(R.string.archive_model_direct_confirm)) },
                    confirmButton = { TextButton(onClick = { confirmDownload = false; download() }) { Text(stringResource(if (partial > 0) R.string.archive_model_resume else R.string.archive_model_direct_download)) } },
                    dismissButton = { TextButton(onClick = { confirmDownload = false }) { Text(stringResource(R.string.close)) } })
                var manageSpeech by remember { mutableStateOf(false) }
                Disclosure(stringResource(R.string.ui_management), manageSpeech) { manageSpeech = it }
                if (manageSpeech) {
                    Text("vosk-model-small-ru-0.22", style = MaterialTheme.typography.labelLarge)
                    ActionFlow {
                        OutlinedButton(enabled = !busy,onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.archive_model_import)) }
                        TextButton(enabled = !busy,onClick = ::verify) { Text(stringResource(R.string.archive_model_verify)) }
                        // Also allow removal of a damaged blob.
                        TextButton(enabled = !busy,onClick = { confirmRemove = true }) { Text(stringResource(R.string.archive_model_remove)) }
                        OutlinedButton(enabled = !busy,onClick = {
                            try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(VoskModelRepository.MODEL_URL))) }
                            catch (e: Exception) { status = modelError(e, R.string.archive_model_error) }
                        }) { Text(stringResource(R.string.archive_model_download)) }
                    }
                    Text(stringResource(R.string.archive_model_cache_size,android.text.format.Formatter.formatShortFileSize(this@AsrModelsActivity,cacheBytes)))
                    Text(stringResource(R.string.archive_model_cache_note),style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled=!busy&&cacheBytes>0,onClick={confirmCacheClear=true}){Text(stringResource(R.string.archive_model_cache_clear))}
                }
                HorizontalDivider()
                Text(stringResource(R.string.ui_speakers), style = MaterialTheme.typography.titleLarge)
                if(speakerSpec==null) Text(stringResource(R.string.archive_speaker_manifest_pending))
                else {
                    Text(stringResource(R.string.archive_speaker_experimental_notice), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(if(speakerInstalled) R.string.archive_model_installed else R.string.archive_model_missing))
                    if(speakerPartial>0 && !speakerInstalled) {
                        Text(stringResource(R.string.archive_model_partial,android.text.format.Formatter.formatShortFileSize(this@AsrModelsActivity,speakerPartial)))
                        TextButton(enabled=!busy,onClick={confirmSpeakerDiscard=true}) { Text(stringResource(R.string.archive_model_discard_partial)) }
                    }
                    if (!speakerInstalled) Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { confirmSpeakerDownload = true }) {
                        Text(stringResource(if(speakerPartial>0) R.string.archive_model_resume else R.string.archive_model_direct_download))
                    }
                    var manageSpeakers by remember { mutableStateOf(false) }
                    Disclosure(stringResource(R.string.ui_management), manageSpeakers) { manageSpeakers = it }
                    if (manageSpeakers) {
                        Text("vosk-model-spk-0.4", style = MaterialTheme.typography.labelLarge)
                        ActionFlow {
                            OutlinedButton(enabled=!busy,onClick={speakerPicker.launch(arrayOf("*/*"))}){Text(stringResource(R.string.archive_model_import))}
                            TextButton(enabled=!busy,onClick={confirmSpeakerRemove=true}){Text(stringResource(R.string.archive_model_remove))}
                            OutlinedButton(enabled=!busy,onClick={try {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(com.dpsmpx.dpcall.archive.SpeakerModelManifest.SOURCE)))} catch(_:Exception){status=getString(R.string.archive_model_error)}}){Text(stringResource(R.string.archive_model_download))}
                        }
                    }
                }
                if(confirmSpeakerDownload) DpDialog(onDismissRequest={confirmSpeakerDownload=false},
                    title={Text("Vosk · vosk-model-spk-0.4")},
                    text={Text(stringResource(R.string.model_speaker_confirm))},
                    confirmButton={TextButton(onClick={confirmSpeakerDownload=false;downloadSpeaker()}){Text(stringResource(if (speakerPartial > 0) R.string.archive_model_resume else R.string.archive_model_direct_download))}},
                    dismissButton={TextButton(onClick={confirmSpeakerDownload=false}){Text(stringResource(R.string.close))}})
                if(confirmSpeakerDiscard) DpDialog(onDismissRequest={confirmSpeakerDiscard=false},
                    title={Text(stringResource(R.string.archive_model_discard_partial))},
                    text={Text(stringResource(R.string.archive_model_discard_confirm))},
                    confirmButton={TextButton(onClick={confirmSpeakerDiscard=false;discardSpeaker()}){Text(stringResource(R.string.archive_model_discard_partial))}},
                    dismissButton={TextButton(onClick={confirmSpeakerDiscard=false}){Text(stringResource(R.string.close))}})
                if(confirmSpeakerRemove) DpDialog(onDismissRequest={confirmSpeakerRemove=false},title={Text(stringResource(R.string.archive_model_remove))},text={Text(stringResource(R.string.archive_model_remove_confirm))},
                    confirmButton={TextButton(onClick={confirmSpeakerRemove=false;removeSpeaker()}){Text(stringResource(R.string.archive_model_remove))}},dismissButton={TextButton(onClick={confirmSpeakerRemove=false}){Text(stringResource(R.string.close))}})
                HorizontalDivider()
                var catalog by remember { mutableStateOf(false) }
                Disclosure(stringResource(R.string.archive_model_research), catalog) { catalog = it }
                if (catalog) for (entry in com.dpsmpx.dpcall.archive.AsrResearchCatalog.entries) {
                    Text(entry.id,style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.archive_model_server_only,entry.approximateSize,entry.license))
                }
                if (confirmRemove) DpDialog(onDismissRequest = { confirmRemove = false },
                    title = { Text(stringResource(R.string.archive_model_remove)) },
                    text = { Text(stringResource(R.string.archive_model_remove_confirm)) },
                    confirmButton = { TextButton(onClick = { confirmRemove = false; remove() }) { Text(stringResource(R.string.archive_model_remove)) } },
                    dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.close)) } })
            }
        }
    }
}
