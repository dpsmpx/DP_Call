// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.util.UUID
import androidx.compose.foundation.verticalScroll

@Composable private fun StorageThresholdMenu(label:Int,value:Int,choices:List<Int>,busy:Boolean,onChange:(Int)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Text(stringResource(label))
    Box{
        OutlinedButton(enabled=!busy,onClick={expanded=true}){
            Text(if(value==0)stringResource(R.string.storage_warning_off) else stringResource(R.string.storage_warning_mib,value))
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
            for(choice in choices)DropdownMenuItem(
                text={Text(if(choice==0)stringResource(R.string.storage_warning_off) else stringResource(R.string.storage_warning_mib,choice))},
                onClick={expanded=false;onChange(choice)})
        }
    }
}

@Composable internal fun ArchiveStorageDialog(
    busy:Boolean,storageUsage:ArchiveStorageUsage?,storageThresholds:ArchiveStorageThresholds,
    storageNotifications:Boolean,onArchiveLimit:(Int)->Unit,onFreeLimit:(Int)->Unit,
    onNotifications:(Boolean)->Unit,onRefresh:()->Unit,onDismiss:()->Unit,onCancel:()->Unit
){
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)onDismiss()},
        title={Text(stringResource(R.string.storage_warning_title))},
        text={
            Column(Modifier.heightIn(max=420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(stringResource(R.string.storage_warning_scope))
                storageUsage?.let{
                    val mib=ArchiveStorageThresholds.MIB.toDouble()
                    Text(stringResource(R.string.storage_warning_usage,it.archiveBytes/mib,it.freeBytes/mib))
                }
                StorageThresholdMenu(R.string.storage_warning_archive_limit,storageThresholds.archiveMiB,
                    ArchiveStorageThresholds.ARCHIVE_CHOICES,busy,onArchiveLimit)
                StorageThresholdMenu(R.string.storage_warning_free_limit,storageThresholds.freeMiB,
                    ArchiveStorageThresholds.FREE_CHOICES,busy,onFreeLimit)
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Switch(checked=storageNotifications,enabled=!busy,onCheckedChange=onNotifications)
                    Text(stringResource(R.string.storage_warning_notifications),modifier=Modifier.padding(start=8.dp))
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(enabled=!busy,onClick=onRefresh){
                    Text(stringResource(R.string.storage_warning_refresh))
                }
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick={onDismiss()}){Text(stringResource(R.string.close))}},
        dismissButton={if(busy)TextButton(onClick=onCancel){Text(stringResource(R.string.archive_cancel))}})
}

