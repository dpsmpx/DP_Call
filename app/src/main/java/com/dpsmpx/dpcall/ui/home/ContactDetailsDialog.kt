// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ContactCardSnapshot
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhoneContactSource
import com.dpsmpx.dpcall.util.CodeValidator

private fun sourceLabel(source:PhoneContactSource)=when(source){
    PhoneContactSource.DEVICE->R.string.phone_contacts_device
    PhoneContactSource.GOOGLE->R.string.phone_contacts_google
    PhoneContactSource.OTHER_ACCOUNT->R.string.phone_contacts_other
    PhoneContactSource.SIM->R.string.phone_contacts_sim
    PhoneContactSource.UNKNOWN->R.string.phone_contacts_unknown
    PhoneContactSource.VCF->R.string.phone_contacts_vcf
    PhoneContactSource.MANUAL->R.string.phone_contacts_manual
}

/** No protected content is loaded here. History opens through the authenticated archive. */
@Composable
internal fun ContactDetailsDialog(card:ContactCardSnapshot,current:Boolean,callFree:Boolean,
    onPeerCall:()->Unit,onDial:(PhoneContactCandidate)->Unit,onHistory:()->Unit,
    onNumberHistory:(PhoneContactCandidate)->Unit,onLink:(PhoneContactCandidate)->Unit,
    onPeerFavorite:()->Unit,onFavorite:(PhoneContactCandidate)->Unit,onDismiss:()->Unit){
    DpDialog(
        bodyScrolls = true, onDismissRequest=onDismiss,title={Text(stringResource(R.string.home_contact_details))},
        text={
            if(!current){
                Text(stringResource(R.string.home_contact_details_unavailable),color=MaterialTheme.colorScheme.error)
            }else{
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    item(key="card-header"){
                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text(card.title,style=MaterialTheme.typography.titleMedium)
                            card.peer?.let{peer->
                                Text(stringResource(R.string.peer_code),style=MaterialTheme.typography.labelMedium)
                                SelectionContainer{Text(peer.identity.code)}
                                TextButton(onClick=onPeerFavorite){
                                    Text(stringResource(if(peer.favorite)R.string.home_peer_remove_favorite else R.string.home_peer_add_favorite))
                                }
                                if(CodeValidator.isValid(peer.identity.code)){
                                    OutlinedButton(enabled=callFree,onClick=onPeerCall,modifier=Modifier.fillMaxWidth()){
                                        Text(stringResource(R.string.home_contact_details_peer_call))
                                    }
                                }else Text(stringResource(R.string.legacy_code),color=MaterialTheme.colorScheme.error)
                            }
                            Text(stringResource(R.string.home_contact_details_numbers,card.rows.size))
                            TextButton(enabled=callFree,onClick=onHistory){Text(stringResource(R.string.home_contact_details_all_history))}
                        }
                    }
                    items(card.rows,key={it.number}){row->
                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            HorizontalDivider()
                            Text(row.name,style=MaterialTheme.typography.titleSmall)
                            SelectionContainer{Text(row.number)}
                            Text(stringResource(sourceLabel(row.source))+(row.simSlot?.let{" · SIM ${it+1}"}?:""),
                                style=MaterialTheme.typography.bodySmall)
                            row.speedSlot?.let{Text(stringResource(R.string.home_contact_details_speed,it),
                                style=MaterialTheme.typography.bodySmall)}
                            if(row.peerLink!=null)Text(stringResource(R.string.home_contact_details_linked),
                                style=MaterialTheme.typography.bodySmall)
                            TextButton(enabled=callFree,onClick={onDial(row)}){Text(stringResource(R.string.sim_dial_open))}
                            TextButton(enabled=callFree,onClick={onNumberHistory(row)}){Text(stringResource(R.string.contact_history_title))}
                            TextButton(onClick={onLink(row)}){
                                Text(stringResource(if(row.peerLink==null)R.string.directory_link else R.string.directory_unlink))
                            }
                            TextButton(onClick={onFavorite(row)}){
                                Text(stringResource(if(row.favorite)R.string.home_contact_details_remove_favorite else R.string.home_contact_details_add_favorite))
                            }
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
}
