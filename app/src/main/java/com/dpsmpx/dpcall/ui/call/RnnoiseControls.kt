// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import com.dpsmpx.dpcall.ui.components.DpDialog
import android.net.Uri
import android.text.format.Formatter
import com.dpsmpx.dpcall.archive.ModelTransport
import com.dpsmpx.dpcall.archive.ui.modelError
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.platform.ModelDownload
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*

@Composable
internal fun RnnoiseControls(store: RnnoiseWeights, idle: Boolean, generation: Int, ready: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var supported by remember { mutableStateOf<Boolean?>(null) }
    var installed by remember { mutableStateOf(false) }
    var operation by remember { mutableStateOf<Job?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableLongStateOf(0L) }
    var confirm by remember { mutableStateOf(false) }
    var percent by remember { mutableIntStateOf(0) }

    fun available() = generation == CallManager.generation &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
        CallManager.uiState.value.state == CallState.IDLE && !ManagedCallUiBridge.occupiesCallSession()

    suspend fun refresh() {
        try {
            val state = withContext(Dispatchers.IO) { store.present() to store.pendingBytes() }
            installed = state.first
            pending = state.second
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            installed = false
            pending = 0L
            failure = context.modelError(e, R.string.rn_install_failed)
        }
        ready(installed)
    }
    LaunchedEffect(store) {
        val loaded = withContext(Dispatchers.IO) { RnnoisePreview.supported }
        if (loaded) refresh()
        supported = loaded
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                operation?.cancel()
                confirm = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            operation?.cancel()
        }
    }

    fun work(action: (Job) -> Unit) {
        if (!available() || operation != null || !idle || supported != true) return
        percent = 0
        failure = null
        operation = scope.launch {
            val job = currentCoroutineContext().job
            try {
                withContext(Dispatchers.IO) {
                    job.ensureActive()
                    action(job)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = context.modelError(e, R.string.rn_install_failed)
            } finally {
                withContext(NonCancellable) {
                    refresh()
                    operation = null
                }
            }
        }
    }

    fun install(uri: Uri?) = work { job ->
        val progress: (Int) -> Unit = { percent = (it * 100L / RnnoiseWeights.ARCHIVE_SIZE).toInt() }
        if (uri != null) {
            require(uri.scheme == "content")
            checkNotNull(context.contentResolver.openInputStream(uri)).use {
                store.install(it, job, progress)
            }
        } else {
            store.download(ModelTransport { offset ->
                ModelDownload.open(offset, { !job.isActive }, ModelDownload.Source.RNNOISE)
            }, job, progress)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) install(uri)
    }
    if (!idle || supported == null) return
    Text(stringResource(R.string.rn_title), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    if (supported != true) {
        Text(stringResource(R.string.rn_unsupported))
        return
    }
    Text(stringResource(R.string.rn_help), style = MaterialTheme.typography.bodySmall)
    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    when {
        operation != null -> {
            Text(if (percent == 100) stringResource(R.string.rn_checking)
                 else stringResource(R.string.rn_progress, percent))
            TextButton(onClick = { operation?.cancel() }) { Text(stringResource(R.string.cancel)) }
        }
        installed -> {
            Text(stringResource(R.string.rn_installed))
            TextButton(onClick = { work { store.delete() } }) { Text(stringResource(R.string.rn_delete)) }
        }
        else -> {
            if (pending > 0) {
                Text(stringResource(R.string.archive_model_partial, Formatter.formatShortFileSize(context, pending)))
                TextButton(onClick = { work { store.discardDownload() } }) {
                    Text(stringResource(R.string.archive_model_discard_partial))
                }
            }
            Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (pending > 0) R.string.archive_model_resume else R.string.rn_download))
            }
            TextButton(onClick = {
                runCatching { picker.launch(arrayOf("*/*")) }.onFailure { failure = context.getString(R.string.rn_install_failed) }
            }) { Text(stringResource(R.string.rn_import)) }
        }
    }
    if (confirm) DpDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.rn_title)) },
        text = { Text(stringResource(R.string.rn_consent)) },
        confirmButton = { TextButton(onClick = { confirm = false; install(null) }) {
            Text(stringResource(if (pending > 0) R.string.archive_model_resume else R.string.llm_download))
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
}
