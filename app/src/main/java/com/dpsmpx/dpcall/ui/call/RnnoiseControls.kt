// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import android.net.Uri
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
    var failed by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var percent by remember { mutableIntStateOf(0) }

    fun available() = generation == CallManager.generation &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
        CallManager.uiState.value.state == CallState.IDLE && !ManagedCallUiBridge.occupiesCallSession()

    suspend fun refresh() {
        installed = withContext(Dispatchers.IO) { store.present() }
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

    fun install(uri: Uri?) {
        if (!available() || operation != null || !idle || supported != true) return
        percent = 0
        failed = false
        operation = scope.launch {
            val job = currentCoroutineContext().job
            val progress: (Int) -> Unit = { percent = (it * 100L / RnnoiseWeights.ARCHIVE_SIZE).toInt() }
            try {
                withContext(Dispatchers.IO) {
                    job.ensureActive()
                    if (uri != null) {
                        require(uri.scheme == "content")
                        checkNotNull(context.contentResolver.openInputStream(uri)).use {
                            store.install(it, job, progress)
                        }
                    } else {
                        ModelDownload.open(0, { !job.isActive }, ModelDownload.Source.RNNOISE).use {
                            require(it.status == 200 && (it.contentLength == -1L ||
                                it.contentLength == RnnoiseWeights.ARCHIVE_SIZE.toLong()))
                            store.install(it.input, job, progress)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                withContext(NonCancellable) {
                    refresh()
                    operation = null
                }
            }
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
    if (failed) Text(stringResource(R.string.rn_install_failed), color = MaterialTheme.colorScheme.error)
    when {
        operation != null -> {
            Text(if (percent == 100) stringResource(R.string.rn_checking)
                 else stringResource(R.string.rn_progress, percent))
            TextButton(onClick = { operation?.cancel() }) { Text(stringResource(R.string.cancel)) }
        }
        installed -> {
            Text(stringResource(R.string.rn_installed))
            TextButton(onClick = {
                operation = scope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.delete() }
                        failed = false
                        refresh()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        operation = null
                    }
                }
            }) { Text(stringResource(R.string.rn_delete)) }
        }
        else -> {
            OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.rn_download))
            }
            TextButton(onClick = {
                runCatching { picker.launch(arrayOf("*/*")) }.onFailure { failed = true }
            }) { Text(stringResource(R.string.rn_import)) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.rn_title)) },
        text = { Text(stringResource(R.string.rn_consent)) },
        confirmButton = { TextButton(onClick = { confirm = false; install(null) }) {
            Text(stringResource(R.string.llm_download))
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
}
