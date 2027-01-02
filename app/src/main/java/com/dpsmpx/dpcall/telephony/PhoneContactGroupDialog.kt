// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ContactDirectorySearch
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhoneContactGrouping

internal class PhoneGroupEdit(val source:PhoneContactCandidate,val rows:List<PhoneContactCandidate>)

@Composable
internal fun PhoneContactGroupDialog(
    session:PhoneGroupEdit,busy:Boolean,onDismiss:()->Unit,
    onConfirm:(PhoneContactCandidate?)->Unit
){
    val source=session.source
    var query by remember(session){mutableStateOf("")}
    var target by remember(session){mutableStateOf<PhoneContactCandidate?>(null)}
    var separate by remember(session){mutableStateOf(false)}
    val choices=remember(session,query){
        session.rows.filter{
            PhoneContactGrouping.canMove(source,it)&&ContactDirectorySearch.matchesPhone(it,query)
        }.sortedWith(compareBy<PhoneContactCandidate>({it.name.lowercase()},{it.number}))
    }
    DpDialog(
        bodyScrolls = true,
        onDismissRequest={if(!busy)onDismiss()},
        title={Text(stringResource(R.string.phone_contacts_group_manage))},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(source.name)
                Text(source.number)
                Text(stringResource(R.string.phone_contacts_group_hint),style=MaterialTheme.typography.bodySmall)
                if(source.groupId!=null){
                    Row(Modifier.fillMaxWidth().selectable(selected=separate,enabled=!busy,role=Role.RadioButton,
                        onClick={separate=true;target=null}),verticalAlignment=Alignment.CenterVertically){
                        RadioButton(selected=separate,onClick=null,enabled=!busy)
                        Text(stringResource(R.string.phone_contacts_group_separate),Modifier.padding(8.dp))
                    }
                }
                Text(stringResource(R.string.phone_contacts_group_target),style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(query,{query=it.take(256)},singleLine=true,enabled=!busy,
                    label={Text(stringResource(R.string.phone_contacts_search))},modifier=Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=180.dp)){
                    items(choices,key={it.number}){row->
                        Row(Modifier.fillMaxWidth().selectable(selected=target==row&&!separate,enabled=!busy,
                            role=Role.RadioButton,onClick={target=row;separate=false}),
                            verticalAlignment=Alignment.CenterVertically){
                            RadioButton(selected=target==row&&!separate,onClick=null,enabled=!busy)
                            Column(Modifier.weight(1f).padding(8.dp)){
                                Text(row.name);Text(row.number,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if(separate)Text(stringResource(R.string.phone_contacts_group_separate_selected))
                else target?.let{Text(stringResource(R.string.phone_contacts_group_selected,it.name,it.number))}
            }
        },
        confirmButton={TextButton(enabled=!busy&&(separate||target!=null),onClick={onConfirm(if(separate)null else target)}){
            Text(stringResource(R.string.phone_contacts_save))
        }},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.cancel))}}
    )
}
