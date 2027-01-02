// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ContactDirectorySearch
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.util.CodeValidator

@Composable
internal fun PeerLinkDialog(row:PhoneContactCandidate,peers:List<Contact>,busy:Boolean,error:Boolean,
    onDismiss:()->Unit,onSave:(PhonePeerLink?)->Unit){
    var query by remember(row){mutableStateOf("")}
    var selected by remember(row){mutableStateOf<PhonePeerLink?>(null)}
    val available=remember(peers){peers.filter{CodeValidator.isValid(it.code)}
        .groupBy{PhonePeerLink(it.code,it.createdAt)}.values.mapNotNull{it.singleOrNull()}}
    val matches=remember(available,query){available.filter{ContactDirectorySearch.matchesPeer(it.name,it.code,query)}}
    val selectedPeer=available.singleOrNull{PhonePeerLink(it.code,it.createdAt)==selected}
    val existing=row.peerLink
    DpDialog(
        bodyScrolls = true, onDismissRequest=onDismiss,
        title={Text(stringResource(if(existing==null)R.string.directory_link else R.string.directory_unlink))},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(row.name);Text(row.number)
                Text(stringResource(R.string.directory_link_hint),style=MaterialTheme.typography.bodySmall)
                if(existing!=null){
                    val peer=available.singleOrNull{PhonePeerLink(it.code,it.createdAt)==existing}
                    Text(peer?.name?:stringResource(R.string.directory_link_missing))
                    Text(existing.code,style=MaterialTheme.typography.bodySmall)
                }else{
                    OutlinedTextField(query,{query=it.take(256)},singleLine=true,enabled=!busy,
                        label={Text(stringResource(R.string.phone_contacts_search))})
                    LazyColumn(Modifier.heightIn(max=180.dp)){
                        items(matches,key={it.code+"-"+it.createdAt}){peer->
                            val id=PhonePeerLink(peer.code,peer.createdAt)
                            TextButton(enabled=!busy,onClick={selected=id}){
                                Column(Modifier.fillMaxWidth()){
                                    Text((if(selected==id)"✓ " else "")+peer.name)
                                    Text(peer.code,style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    if(matches.isEmpty())Text(stringResource(R.string.directory_no_matches))
                    selectedPeer?.let{Text(stringResource(R.string.directory_link_selected,it.name))}
                }
                if(error)Text(stringResource(R.string.directory_link_error),color=MaterialTheme.colorScheme.error)
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton={TextButton(enabled=!busy&&(existing!=null||selectedPeer!=null),
            onClick={onSave(if(existing!=null)null else selected)}){
            Text(stringResource(if(existing==null)R.string.directory_link else R.string.directory_unlink))}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.archive_cancel))}})
}
