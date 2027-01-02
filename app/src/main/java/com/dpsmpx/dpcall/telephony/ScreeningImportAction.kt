// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy
import com.dpsmpx.dpcall.archive.ScreeningRuleImport
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

/** Read a bounded UTF-8 file from explicit SAF selection. No persisted URI permission. */
@Composable
internal fun ScreeningImportAction(rules: LocalScreeningPolicy.Rules?, enabled: Boolean,
    onApply: (ScreeningRuleImport.Preview, () -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ScreeningRuleImport.Preview?>(null) }
    val latest by rememberUpdatedState(rules)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val snapshot = latest
        if (uri != null && snapshot != null && !reading) {
            reading = true; error = false; preview = null
            scope.launch {
                try {
                    preview = withContext(Dispatchers.IO) {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                            val out = ByteArrayOutputStream()
                            val buffer = ByteArray(4096)
                            while (true) {
                                ensureActive()
                                val count = stream.read(buffer)
                                if (count < 0) break
                                require(count > 0 && out.size() + count <= ScreeningRuleImport.MAX_BYTES)
                                out.write(buffer,0,count)
                            }
                            out.toByteArray()
                        } ?: throw IllegalArgumentException("No file")
                        ScreeningRuleImport.preview(bytes,snapshot)
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = true }
                finally { reading = false }
            }
        }
    }
    OutlinedButton(enabled = enabled && !reading && rules != null, onClick = {
        error = false
        runCatching { picker.launch(arrayOf("text/plain","application/octet-stream")) }.onFailure { error = true }
    }) { Text(stringResource(R.string.screening_import)) }
    if (reading) LinearProgressIndicator()
    if (error) Text(stringResource(R.string.screening_import_error), color = MaterialTheme.colorScheme.error)
    preview?.let { plan ->
        val fresh = rules == plan.expected
        DpDialog(onDismissRequest = { preview = null },
            title = { Text(stringResource(R.string.screening_import)) },
            text = { Text(if (fresh) stringResource(R.string.screening_import_preview,
                plan.added, plan.retained, plan.duplicates) else stringResource(R.string.screening_import_stale)) },
            confirmButton = { TextButton(enabled = enabled && fresh, onClick = {
                onApply(plan) { preview = null }
            }) { Text(stringResource(R.string.done)) } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
