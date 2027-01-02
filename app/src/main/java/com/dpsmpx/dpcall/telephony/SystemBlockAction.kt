// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.SystemBlockPolicy
import com.dpsmpx.dpcall.archive.SystemBlockPolicy.Status
import kotlinx.coroutines.*

@Composable
internal fun SystemBlockAction(enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(enabled = enabled, onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.system_block_title))
    }
    if (open) SystemBlockDialog(onDismiss = { open = false })
}

@Composable
private fun SystemBlockDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var supported by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf<Pair<String, Status>?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val number = SystemBlockPolicy.number(input)
    val status = checked?.takeIf { it.first == number }?.second ?: Status.UNKNOWN
    val foreground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    // Invalidate prior status/confirmation on pause or role change; no cached write authority.
    LaunchedEffect(lifecycleState) {
        checked = null
        confirm = null
        supported = foreground && withContext(Dispatchers.IO) { SystemBlockedNumbers.available(context) }
    }
    fun check() {
        val requested = number ?: return
        if (busy || !RouteForeground.isAllowed(context, lifecycle)) return
        busy = true; message = null
        scope.launch {
            try {
                val current = withContext(Dispatchers.IO) { SystemBlockedNumbers.status(context, requested) }
                if (requested == SystemBlockPolicy.number(input) && RouteForeground.isAllowed(context,lifecycle))
                    checked = requested to current
            } finally { busy = false }
        }
    }
    DpDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.system_block_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.system_block_notice), style = MaterialTheme.typography.bodySmall)
                if (!supported) Text(stringResource(R.string.system_block_unavailable), color = MaterialTheme.colorScheme.error)
                OutlinedTextField(input, { input = it.take(81); checked = null; message = null }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), enabled = supported && !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    label = { Text(stringResource(R.string.screening_number)) })
                Text(stringResource(when (status) {
                    Status.UNKNOWN -> R.string.system_block_unknown
                    Status.BLOCKED -> R.string.system_block_blocked
                    Status.NOT_BLOCKED -> R.string.system_block_not_blocked
                }))
                OutlinedButton(enabled = supported && !busy && number != null && foreground, onClick = ::check) {
                    Text(stringResource(R.string.system_block_check))
                }
                OutlinedButton(enabled = supported && !busy && number != null && status == Status.NOT_BLOCKED && foreground,
                    onClick = { confirm = number }) { Text(stringResource(R.string.system_block_add)) }
                TextButton(enabled = supported && !busy && foreground, onClick = {
                    if (RouteForeground.isAllowed(context,lifecycle)) {
                        busy = true
                        scope.launch {
                            try {
                                val intent = withContext(Dispatchers.IO) { SystemBlockedNumbers.manageIntent(context) }
                                if (intent != null && RouteForeground.isAllowed(context,lifecycle))
                                    runCatching { context.startActivity(intent) }.onFailure { message = R.string.system_block_unavailable }
                                else message = R.string.system_block_unavailable
                            } finally { busy = false }
                        }
                    }
                }) { Text(stringResource(R.string.system_block_manage)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(stringResource(it)) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.close)) } })
    confirm?.let { requested ->
        DpDialog(onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.system_block_add)) },
            text = { Text(stringResource(R.string.system_block_confirm, requested)) },
            confirmButton = { TextButton(enabled = !busy && foreground && requested == number, onClick = {
                confirm = null
                if (!busy && RouteForeground.isAllowed(context,lifecycle) && requested == SystemBlockPolicy.number(input)) {
                    busy = true
                    checked = null
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) {
                                SystemBlockedNumbers.add(context, requested, requested) {
                                    RouteForeground.isAllowed(context,lifecycle)
                                }
                            }
                            message = when (result) {
                                SystemBlockedNumbers.Result.ADDED -> R.string.system_block_added
                                SystemBlockedNumbers.Result.ALREADY_BLOCKED -> R.string.system_block_blocked
                                SystemBlockedNumbers.Result.UNAVAILABLE -> R.string.system_block_unavailable
                                SystemBlockedNumbers.Result.UNCONFIRMED -> R.string.system_block_unconfirmed
                            }
                            // Re-read actual provider status, never assume a successful block.
                            val live = withContext(Dispatchers.IO) { SystemBlockedNumbers.status(context, requested) }
                            if (RouteForeground.isAllowed(context,lifecycle) && requested == SystemBlockPolicy.number(input))
                                checked = requested to live
                        } finally { busy = false }
                    }
                }
            }) { Text(stringResource(R.string.system_block_add)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
