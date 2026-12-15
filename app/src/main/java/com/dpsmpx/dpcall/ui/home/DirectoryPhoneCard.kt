// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(group.rows.first().name,style=MaterialTheme.typography.titleMedium)
            if(onDetails!=null)TextButton(onClick=onDetails){Text(stringResource(R.string.home_contact_details))}
            if(group.rows.size>1)TextButton(onClick=onGroupHistory){Text(stringResource(R.string.contact_history_title))}
            for(row in group.rows)DirectoryPhoneRow(row,enabled,onDial,onLink,onHistory)
        }
    }
}
@Composable
internal fun DirectoryPhoneRow(row:PhoneContactCandidate,enabled:Boolean,
    onDial:(PhoneContactCandidate)->Unit,onLink:(PhoneContactCandidate)->Unit,onHistory:(PhoneContactCandidate)->Unit){
    Column(Modifier.fillMaxWidth()){
        Text(if(row.favorite)"★ "+row.name else row.name,style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Text(row.number,modifier=Modifier.weight(1f))
            TextButton(enabled=enabled,onClick={onDial(row)}){Text(stringResource(R.string.sim_dial_open))}
        }
        TextButton(onClick={onHistory(row)}){Text(stringResource(R.string.contact_history_title))}
        TextButton(onClick={onLink(row)}){
            Text(stringResource(if(row.peerLink==null)R.string.directory_link else R.string.directory_unlink))
        }
    }
}
