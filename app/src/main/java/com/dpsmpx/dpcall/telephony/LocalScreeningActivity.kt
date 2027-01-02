// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.dpsmpx.dpcall.ui.components.PageTitle
import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Action
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Rules
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.*

/** Non-exported screen. Acquiring the OS role never enables blocking. */
class LocalScreeningActivity : ComponentActivity() {
    private var rules by mutableStateOf<Rules?>(null)
    private var busy by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var available by mutableStateOf(false)
    private var held by mutableStateOf(false)
    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { DPCallTheme { Content() } }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        available = ScreeningRole.available(this)
        held = ScreeningRole.held(this)
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                rules = withContext(Dispatchers.IO) { LocalScreeningStore(this@LocalScreeningActivity).read() }
                failed = rules == null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { rules = null; failed = true }
            finally { busy = false }
        }
    }

    private fun change(transform: (Rules) -> Rules, done: () -> Unit = {}) {
        if (busy || rules == null || !RouteForeground.isAllowed(this, lifecycle)) return
        val expected=rules ?: return
        busy = true; failed = false
        lifecycleScope.launch {
            try {
                rules = withContext(Dispatchers.IO) { LocalScreeningStore(this@LocalScreeningActivity).update{live->require(live==expected);transform(live)} }
                done()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                failed = true
                rules=withContext(Dispatchers.IO){LocalScreeningStore(this@LocalScreeningActivity).read()}
            }
            finally { held = ScreeningRole.held(this@LocalScreeningActivity); busy = false }
        }
    }

    @Composable
    private fun Content() {
        var input by remember { mutableStateOf("") }
        var pending by remember { mutableStateOf<Pair<String, Action>?>(null) }
        val snapshot = rules
        Scaffold(topBar = { PageTitle(stringResource(R.string.screening_title)) { finish() } }) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding).imePadding(),
                contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                val listLimit = maxHeight
                Column(Modifier.widthIn(max = 780.dp).fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.screening_notice), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(if (held) R.string.screening_role_held else R.string.screening_role_missing))
                    if (available && !held) {
                        OutlinedButton(enabled = !busy, onClick = {
                            if (RouteForeground.isAllowed(this@LocalScreeningActivity, lifecycle)) {
                                val intent = ScreeningRole.request(this@LocalScreeningActivity)
                                if (intent != null) runCatching { roleRequest.launch(intent) }.onFailure { failed = true }
                                else failed = true
                            }
                        }) { Text(stringResource(R.string.screening_request_role)) }
                    }
                    Row {
                        Switch(checked = snapshot?.enabled == true && held,
                            enabled = !busy && snapshot != null && (held || snapshot.enabled),
                            onCheckedChange = { enabled -> change({ it.copy(enabled = enabled) }) })
                        Text(stringResource(R.string.screening_enabled), modifier = Modifier.padding(12.dp))
                    }
                    if (snapshot?.enabled == true && !held) {
                        TextButton(enabled = !busy, onClick = { change({ it.copy(enabled = false) }) }) {
                            Text(stringResource(R.string.screening_disable_saved))
                        }
                    }
                    OutlinedTextField(input, { input = it.take(81) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), enabled = !busy && snapshot != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        label = { Text(stringResource(R.string.screening_number)) })
                    val normalized = LocalScreeningPolicy.number(input)
                    ActionFlow {
                        for (action in Action.values()) OutlinedButton(
                            enabled = !busy && snapshot != null && normalized != null,
                            onClick = { normalized?.let { pending = it to action } }) {
                            Text(stringResource(if (action == Action.BLOCK) R.string.screening_block else R.string.screening_allow))
                        }
                    }
                    SystemBlockAction(!busy)
                    ScreeningDatasetAction(!busy)
                    ScreeningImportAction(snapshot, !busy) { plan, done ->
                        change({ com.dpsmpx.dpcall.archive.ScreeningRuleImport.apply(it, plan) }, done)
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(R.string.screening_error), color = MaterialTheme.colorScheme.error)
                    LazyColumn(Modifier.heightIn(max = listLimit).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(snapshot?.entries?.entries?.sortedBy { it.key }.orEmpty(), key = { it.key }) { row ->
                            Row(Modifier.fillMaxWidth()) {
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(row.key)
                                    Text(stringResource(if (row.value == Action.BLOCK) R.string.screening_block else R.string.screening_allow),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(enabled = !busy, onClick = { change({ LocalScreeningPolicy.edit(it, row.key, null) }) }) {
                                    Text(stringResource(R.string.delete))
                                }
                            }
                        }
                    }
                    TextButton(onClick = { finish() }) { Text(stringResource(R.string.close)) }
                }
            }
        }
        pending?.let { (number, action) ->
            DpDialog(onDismissRequest = { pending = null },
                title = { Text(stringResource(if (action == Action.BLOCK) R.string.screening_block else R.string.screening_allow)) },
                text = { Text(stringResource(R.string.screening_confirm, number)) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    pending = null
                    change({ LocalScreeningPolicy.edit(it, number, action) }) { input = "" }
                }) { Text(stringResource(R.string.done)) } },
                dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } })
        }
    }
}
