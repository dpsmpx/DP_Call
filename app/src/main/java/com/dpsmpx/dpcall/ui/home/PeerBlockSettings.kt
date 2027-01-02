// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.PeerBlockStore
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.data.ContactsRepository

@Composable
internal fun PeerBlockSettings() {
    val context = LocalContext.current
    val store = remember(context) { PeerBlockStore.get(context) }
    val rules by store.rules.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.peer_block_count, rules.size))
    }
    if (open) PeerBlockDialog(onDismiss = { open = false })
}

@Composable
private fun PeerBlockDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { PeerBlockStore.get(context) }
    val repo = remember(context) { ContactsRepository(context.applicationContext) }
    val contacts by repo.contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val rules by store.rules.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var chooseContact by remember { mutableStateOf(false) }
    val names = remember(contacts) { contacts.associate { it.code.uppercase() to it.name } }
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.peer_block_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.peer_block_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(input, { input = it.take(201); failed = false },
                    modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.peer_block_code)) })
                ActionFlow {
                    TextButton(onClick = {
                        val code = CodeValidator.extract(input)
                        if (code == null) failed = true else { pending = code; failed = false }
                    }, enabled = input.isNotBlank()) { Text(stringResource(R.string.peer_block_add)) }
                    TextButton(onClick = { chooseContact = true }, enabled = contacts.isNotEmpty()) {
                        Text(stringResource(R.string.peer_block_choose))
                    }
                }
                if (failed) Text(stringResource(R.string.peer_block_error), color = MaterialTheme.colorScheme.error)
                if (rules.isEmpty()) Text(stringResource(R.string.peer_block_empty))
                LazyColumn(Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(rules.sorted(), key = { it }) { code ->
                        Column {
                            names[code]?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                            Text(code, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { failed = !store.setBlocked(code, false) }) {
                                Text(stringResource(R.string.peer_block_remove))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
    if (chooseContact) DpDialog(
        bodyScrolls = true,
        onDismissRequest = { chooseContact = false },
        title = { Text(stringResource(R.string.peer_block_choose)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(contacts.filter { CodeValidator.isValid(it.code) }, key = { it.code }) { contact ->
                    TextButton(onClick = { chooseContact = false; pending = contact.code }) { Text(contact.name) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { chooseContact = false }) { Text(stringResource(R.string.cancel)) } })
    pending?.let { code ->
        DpDialog(onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.peer_block_add)) },
            text = { Text(stringResource(R.string.peer_block_confirm, names[code.uppercase()] ?: code)) },
            confirmButton = { TextButton(onClick = {
                failed = !store.setBlocked(code, true)
                if (!failed) input = ""
                pending = null
            }) { Text(stringResource(R.string.peer_block_add)) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
