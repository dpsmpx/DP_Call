// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.SystemContactEditorPolicy
import com.dpsmpx.dpcall.archive.SystemContactEditorPolicy.Draft

/** One chooser/editor action at a time; no saved URI, no auto-import on return. */
@Composable
internal fun SystemContactActions(enabled: Boolean, draftRow: PhoneContactCandidate?,
                                  onClearDraft: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pendingCreate by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var returned by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val editor = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        busy = false
        returned = true // RESULT_OK is not proof of provider persistence.
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        busy = false
        selected = uri?.takeIf(SystemContactEditor::validSelection)
        error = uri != null && selected == null
    }
    fun launch(intent: android.content.Intent?) {
        if (busy || !enabled || !RouteForeground.isAllowed(context,lifecycle)) return
        if (intent == null) { error = true; return }
        busy = true; error = false; returned = false
        runCatching { editor.launch(intent) }.onFailure { busy = false; error = true }
    }
    var expanded by remember { mutableStateOf(false) }
    TextButton(enabled=enabled&&!busy,onClick={expanded=!expanded}) {
        Text(stringResource(R.string.system_contacts_title))
    }
    if (expanded) {
        Text(stringResource(R.string.system_contacts_notice),style=MaterialTheme.typography.bodySmall)
        ActionFlow {
            OutlinedButton(enabled=enabled&&!busy,onClick={pendingCreate=true}) {
                Text(stringResource(R.string.system_contacts_create))
            }
            OutlinedButton(enabled=enabled&&!busy,onClick={
                if (RouteForeground.isAllowed(context,lifecycle)) {
                    selected=null; busy=true; error=false; returned=false
                    runCatching{picker.launch(null)}.onFailure{busy=false;error=true}
                }
            }) { Text(stringResource(R.string.system_contacts_choose)) }
        }
    }
    if (error) Text(stringResource(R.string.system_contacts_error),color=MaterialTheme.colorScheme.error)
    if (returned) Text(stringResource(R.string.system_contacts_return),style=MaterialTheme.typography.bodySmall)
    if (pendingCreate) DpDialog(onDismissRequest={pendingCreate=false},
        title={Text(stringResource(R.string.system_contacts_create))},
        text={Text(stringResource(R.string.system_contacts_notice))},
        confirmButton={TextButton(enabled=enabled&&!busy,onClick={pendingCreate=false;launch(SystemContactEditor.create())}) {
            Text(stringResource(R.string.system_contacts_open))
        }},dismissButton={TextButton(onClick={pendingCreate=false}){Text(stringResource(R.string.cancel))}})
    selected?.let { uri ->
        DpDialog(onDismissRequest={selected=null},
            title={Text(stringResource(R.string.system_contacts_choose))},
            text={Text(stringResource(R.string.system_contacts_edit_confirm))},
            confirmButton={TextButton(enabled=enabled&&!busy,onClick={selected=null;launch(SystemContactEditor.edit(uri))}) {
                Text(stringResource(R.string.system_contacts_open))
            }},dismissButton={TextButton(onClick={selected=null}){Text(stringResource(R.string.cancel))}})
    }
    draftRow?.let { row ->
        val draft = SystemContactEditorPolicy.draft(row.name,row.number)
        DpDialog(onDismissRequest=onClearDraft,
            title={Text(stringResource(R.string.system_contacts_copy))},
            text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(row.name);Text(row.number)
                Text(stringResource(R.string.system_contacts_copy_confirm))
                if(draft==null)Text(stringResource(R.string.system_contacts_error),color=MaterialTheme.colorScheme.error)
            }},
            confirmButton={TextButton(enabled=enabled&&!busy&&draft!=null,onClick={
                onClearDraft();launch(draft?.let{SystemContactEditor.create(it)})
            }) { Text(stringResource(R.string.system_contacts_open)) }},
            dismissButton={TextButton(onClick=onClearDraft){Text(stringResource(R.string.cancel))}})
    }
}
