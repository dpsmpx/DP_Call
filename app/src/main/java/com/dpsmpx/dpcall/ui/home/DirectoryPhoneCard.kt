// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.PhoneContactImport
import com.dpsmpx.dpcall.archive.PhoneContactCandidate

/** Phone numbers never pass through the P2P identity or call action. */
@Composable
internal fun DirectoryPhoneCard(group:PhoneContactImport.Group,enabled:Boolean,
    onLink:(PhoneContactCandidate)->Unit,onDial:(PhoneContactCandidate)->Unit,
    onHistory:(PhoneContactCandidate)->Unit,onGroupHistory:()->Unit,onDetails:(()->Unit)?=null){
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (group.rows.size > 1) {
                TextButton(onClick = onGroupHistory) { Text(stringResource(R.string.contact_history_title)) }
            }
            for (row in group.rows) key(row.number) {
                DirectoryPhoneRow(row, enabled, onDial, onLink, onHistory, onDetails)
            }
        }
    }
}

@Composable
internal fun DirectoryPhoneRow(
    row: PhoneContactCandidate, enabled: Boolean,
    onDial: (PhoneContactCandidate) -> Unit, onLink: (PhoneContactCandidate) -> Unit,
    onHistory: (PhoneContactCandidate) -> Unit, onDetails: (() -> Unit)? = null
) {
    var menu by remember(row) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (row.favorite) "★ " + row.name else row.name, style = MaterialTheme.typography.titleMedium)
            Text(row.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalIconButton(enabled = enabled, onClick = { onDial(row) }) {
            Icon(Icons.Default.Call, stringResource(R.string.sim_dial_open) + " · " + row.number)
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, stringResource(R.string.ui_actions) + " · " + row.number)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (onDetails != null) DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_contact_details)) },
                    onClick = { menu = false; onDetails() })
                DropdownMenuItem(text = { Text(stringResource(R.string.contact_history_title)) },
                    onClick = { menu = false; onHistory(row) })
                DropdownMenuItem(
                    text = { Text(stringResource(if (row.peerLink == null) R.string.directory_link else R.string.directory_unlink)) },
                    onClick = { menu = false; onLink(row) })
            }
        }
    }
}
