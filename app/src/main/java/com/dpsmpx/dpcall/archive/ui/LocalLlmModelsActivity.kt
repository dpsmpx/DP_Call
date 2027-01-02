// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.PageTitle
import com.dpsmpx.dpcall.ui.components.Disclosure
import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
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
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.LocalLlmModelRepository
import com.dpsmpx.dpcall.archive.platform.LocalInference
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.*

/** Public model management is independent of the protected conversation. */
class LocalLlmModelsActivity:ComponentActivity(){
    private lateinit var repository:LocalLlmModelRepository
    private var operation:Job?=null
    private var busy by mutableStateOf(false)
    private var picking by mutableStateOf(false)
    private var states by mutableStateOf<Map<LocalLanguageModel,ModelFileInfo>>(emptyMap())
    private var partial by mutableStateOf<Map<LocalLanguageModel, Long>>(emptyMap())
    private var downloadChoice by mutableStateOf<LocalLanguageModel?>(null)
    private var active by mutableStateOf<LocalLanguageModel?>(null)
    private var copied by mutableLongStateOf(0L)
    private var failure by mutableStateOf<String?>(null)
    private var confirm by mutableStateOf<LocalLanguageModel?>(null)
    private val q4Picker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        picking=false;if(uri!=null&&!busy)install(LocalLanguageModel.Q4,uri)
    }
    private val q8Picker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        picking=false;if(uri!=null&&!busy)install(LocalLanguageModel.Q8,uri)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repository=LocalLlmModelRepository(this)
        setContent{DPCallTheme{Content()}}
        refresh()
    }
    override fun onStop(){operation?.cancel();confirm=null;downloadChoice=null;super.onStop()}
    private fun work(model:LocalLanguageModel?=null,
        action:(Job)->Map<LocalLanguageModel,ModelFileInfo>){
        if(busy)return
        busy=true;failure=null;active=model;copied=0
        operation=lifecycleScope.launch{
            val worker=currentCoroutineContext().job
            try{
                states=withContext(Dispatchers.IO){action(worker)}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){failure=modelError(e, R.string.archive_llm_error)}
            finally{
                // A failed/cancelled operation may have changed a file. Show fresh
                // metadata, never keep a stale verified badge for that model.
                if(!worker.isActive||failure != null){
                    val inspected=withContext(NonCancellable+Dispatchers.IO){runCatching{repository.inspect()}.getOrNull()}
                    states=inspected?:emptyMap()
                }
                partial = withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { repository.partial() }.getOrDefault(emptyMap())
                }
                busy=false;active=null
            }
        }
    }
    private fun refresh()=work{repository.inspect(cancelled={!it.isActive})}
    private fun verify(model:LocalLanguageModel)=work(model){repository.inspect(model){!it.isActive}}
    private fun remove(model:LocalLanguageModel)=work(model){worker->
        worker.ensureActive();repository.remove(model)
    }
    private fun install(model:LocalLanguageModel,uri:Uri?)=work(model){worker->
        var reported=-4L*1024*1024
        val progress: (Long) -> Unit = { bytes ->
            if(bytes < reported || bytes-reported>=4*1024*1024||bytes==model.bytes){
                reported=bytes
                runOnUiThread{if(worker.isActive)copied=bytes}
            }
        }
        if (uri == null) repository.download(model, { !worker.isActive }, progress)
        else {
            require(uri.scheme == "content")
            repository.install(model, { contentResolver.openInputStream(uri) ?: error("Model unavailable") },
                { !worker.isActive }, progress)
        }
    }
    private fun pick(model:LocalLanguageModel){
        if(busy||picking)return
        picking=true
        try{
            when(model){
                LocalLanguageModel.Q4->q4Picker.launch(arrayOf("*/*"))
                LocalLanguageModel.Q8->q8Picker.launch(arrayOf("*/*"))
            }
        }catch(_:Exception){picking=false;failure=getString(R.string.archive_llm_error)}
    }
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun Content(){
        Scaffold(topBar = { PageTitle(stringResource(R.string.ui_summary)) { finish() } }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(stringResource(if (LocalInference.supported()) R.string.archive_llm_notice
                    else R.string.llm_unsupported), style = MaterialTheme.typography.bodySmall)
                if(com.dpsmpx.dpcall.BuildConfig.EXPERIMENTAL_LLM &&
                    android.os.Build.VERSION.SDK_INT>=30 && android.os.Process.is64Bit() &&
                    android.os.Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a")){
                    OutlinedButton(enabled=!busy&&!picking&&states.values.any{
                        it.state==ModelFileState.PRESENT_UNVERIFIED||it.state==ModelFileState.VERIFIED
                    },onClick={
                        try{startActivity(Intent().setClassName(packageName,"com.dpsmpx.dpcall.llmqa.QaActivity"))}
                        catch(_:Exception){failure=getString(R.string.archive_llm_error)}
                    }){Text(stringResource(R.string.archive_llm_device_qa))}
                }
                Text(stringResource(R.string.archive_llm_storage,
                    Formatter.formatShortFileSize(this@LocalLlmModelsActivity,states.values.sumOf{it.storedBytes}+partial.values.sum())))
                if(busy){
                    val model=active
                    if(model!=null&&copied>0)LinearProgressIndicator(progress={(copied.toFloat()/model.bytes).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (model != null && copied > 0) Text(stringResource(R.string.model_bytes_progress,
                        Formatter.formatShortFileSize(this@LocalLlmModelsActivity,copied),
                        Formatter.formatShortFileSize(this@LocalLlmModelsActivity,model.bytes)))
                    TextButton(onClick={operation?.cancel()}){Text(stringResource(R.string.archive_cancel_asr))}
                }
                failure?.let { Text(it, color=MaterialTheme.colorScheme.error) }
                TextButton(enabled=!busy&&!picking,onClick=::refresh){Text(stringResource(R.string.archive_llm_refresh))}
                for(model in LocalLanguageModel.entries){
                    HorizontalDivider()
                    Text(model.title,style=MaterialTheme.typography.titleMedium)
                    Text(Formatter.formatShortFileSize(this@LocalLlmModelsActivity,model.bytes)+" · "+model.license,
                        style = MaterialTheme.typography.bodySmall)
                    val state=states[model]?.state
                    Text(stringResource(when(state){
                        ModelFileState.MISSING->R.string.archive_llm_missing
                        ModelFileState.PRESENT_UNVERIFIED->R.string.archive_llm_unverified
                        ModelFileState.VERIFIED->R.string.archive_model_installed
                        ModelFileState.DAMAGED->R.string.archive_llm_damaged
                        null->R.string.archive_llm_unavailable
                    }))
                    val pending = partial[model] ?: 0L
                    if (pending > 0) Text(stringResource(R.string.archive_model_partial,
                        Formatter.formatShortFileSize(this@LocalLlmModelsActivity, pending)))
                    if (LocalInference.supported() && state == ModelFileState.MISSING) {
                        Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && !picking, onClick = { downloadChoice = model }) {
                            Text(stringResource(if (pending > 0) R.string.llm_resume else R.string.llm_download))
                        }
                    }
                    var expanded by remember(model) { mutableStateOf(false) }
                    Disclosure(stringResource(R.string.ui_management), expanded) { expanded = it }
                    if (expanded) ActionFlow {
                        if (state == ModelFileState.MISSING) OutlinedButton(enabled=!busy&&!picking,onClick={pick(model)}){
                            Text(stringResource(R.string.archive_llm_import))
                        }
                        if (state != null && state != ModelFileState.MISSING) TextButton(enabled=!busy&&!picking,onClick={verify(model)}){
                            Text(stringResource(R.string.archive_model_verify))
                        }
                        if (state != null && (state != ModelFileState.MISSING || pending > 0)) TextButton(enabled=!busy&&!picking,onClick={confirm=model}){
                            Text(stringResource(R.string.archive_model_remove))
                        }
                        OutlinedButton(enabled=!busy&&!picking,onClick={
                            try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(model.source)))}catch(_:Exception){failure=getString(R.string.archive_llm_error)}
                        }){Text(stringResource(R.string.archive_llm_source))}
                    }
                }
                downloadChoice?.let { model ->
                    DpDialog(onDismissRequest = { downloadChoice = null }, title = { Text(model.title) },
                        text = { Text(stringResource(R.string.llm_confirm_download,
                            Formatter.formatShortFileSize(this@LocalLlmModelsActivity, model.bytes))) },
                        confirmButton = { TextButton(onClick = { downloadChoice = null; install(model, null) }) {
                            Text(stringResource(if ((partial[model] ?: 0L) > 0) R.string.llm_resume else R.string.llm_download))
                        } },
                        dismissButton = { TextButton(onClick = { downloadChoice = null }) {
                            Text(stringResource(R.string.archive_cancel))
                        } })
                }
                confirm?.let{model->DpDialog(onDismissRequest={confirm=null},title={Text(model.title)},
                    text={Text(stringResource(R.string.archive_model_remove_confirm))},
                    confirmButton={TextButton(onClick={confirm=null;remove(model)}){Text(stringResource(R.string.archive_model_remove))}},
                    dismissButton={TextButton(onClick={confirm=null}){Text(stringResource(R.string.close))}})}
            }
        }
    }
}
