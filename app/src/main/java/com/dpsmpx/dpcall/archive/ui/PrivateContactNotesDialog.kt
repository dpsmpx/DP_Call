// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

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
import com.dpsmpx.dpcall.archive.*

@Composable
internal fun PrivateContactNotesDialog(scope:HistoryContactScope,rows:List<PrivateContactNote>?,failed:Boolean,busy:Boolean,
    onSave:(PrivateContactNoteKey,PrivateContactNote?,String?)->Unit,onDismiss:()->Unit,onCancel:()->Unit){
    val keys=remember(scope){scope.noteKeys()}
    val byKey=remember(rows){rows.orEmpty().associateBy{it.key}}
    var selected by remember(scope){mutableStateOf<PrivateContactNoteKey?>(null)}
    val saved=selected?.let{byKey[it]}
    var draft by remember(selected,saved){mutableStateOf(saved?.text.orEmpty())}
    var remove by remember(selected,saved){mutableStateOf(false)}
    var discard by remember(selected,saved){mutableStateOf(false)}
    val dirty=selected!=null&&draft!=saved?.text.orEmpty()
    val key=selected
    fun back(){if(dirty)discard=true else if(key!=null)selected=null else onDismiss()}
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)back()},title={Text(stringResource(R.string.home_private_notes_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.home_private_notes_hint),style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.home_private_notes_error),color=MaterialTheme.colorScheme.error)
            if(rows!=null&&!failed){
                if(key==null){
                    Text(stringResource(R.string.home_private_notes_pick))
                    LazyColumn(Modifier.heightIn(max=300.dp)){
                        items(keys,key={it.kind.name+":"+it.value}){item->
                            TextButton(enabled=!busy,onClick={selected=item},modifier=Modifier.fillMaxWidth()){
                                Column{
                                    Text(item.value)
                                    if(byKey.containsKey(item))Text(stringResource(R.string.home_private_notes_saved),
                                        style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }else{
                    Text(key.value,style=MaterialTheme.typography.labelMedium)
                    OutlinedTextField(draft,{if(it.length<=PrivateContactNotes.MAX_TEXT_BYTES)draft=it},enabled=!busy,
                        label={Text(stringResource(R.string.home_private_notes_text))},modifier=Modifier.fillMaxWidth(),
                        minLines=3,maxLines=6)
                    Text(stringResource(R.string.home_private_notes_limit,draft.toByteArray(Charsets.UTF_8).size),
                        style=MaterialTheme.typography.bodySmall)
                    if(saved!=null)TextButton(enabled=!busy,onClick={remove=true}){
                        Text(stringResource(R.string.home_private_notes_remove))
                    }
                }
            }
        }},
        confirmButton={
            if(key!=null&&rows!=null&&!failed)TextButton(enabled=!busy&&dirty&&PrivateContactNotes.validText(draft),
                onClick={onSave(key,saved,draft)}){Text(stringResource(R.string.phone_contacts_save))}
            else TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.close))}
        },
        dismissButton={TextButton(onClick={if(busy)onCancel()else back()}){
            Text(stringResource(R.string.archive_cancel))
        }})
    if(remove&&key!=null&&saved!=null&&!busy)DpDialog(onDismissRequest={remove=false},
        text={Text(stringResource(R.string.home_private_notes_confirm_remove))},
        confirmButton={TextButton(onClick={remove=false;onSave(key,saved,null)}){
            Text(stringResource(R.string.home_private_notes_remove))}},
        dismissButton={TextButton(onClick={remove=false}){Text(stringResource(R.string.archive_cancel))}})
    if(discard&&!busy)DpDialog(onDismissRequest={discard=false},
        text={Text(stringResource(R.string.home_private_notes_discard))},
        confirmButton={TextButton(onClick={discard=false;selected=null}){Text(stringResource(R.string.archive_cancel))}},
        dismissButton={TextButton(onClick={discard=false}){Text(stringResource(R.string.close))}})
}
