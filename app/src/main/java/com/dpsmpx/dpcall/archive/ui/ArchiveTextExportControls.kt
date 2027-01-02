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

@Composable internal fun ArchiveTextExportControls(
    extension:String,unlocked:Boolean,busy:Boolean,awaitingCredential:Boolean,
    analysis:Boolean=false,subtitle:Boolean=false,range:Boolean=false,onExport:()->Unit,onCancel:()->Unit
){
    if(!unlocked){
        Text(stringResource(R.string.archive_text_export_reauth))
        TextButton(enabled=!busy&&!awaitingCredential,onClick={onCancel()}){Text(stringResource(R.string.archive_cancel))}
    }else if(!busy)DpDialog(onDismissRequest={onCancel()},
        title={Text(stringResource(R.string.archive_text_export))},
        text={Text(stringResource(when{
            range->R.string.home_range_export_warning
            analysis->R.string.home_analysis_export_warning
            subtitle->R.string.home_subtitle_export_warning
            else->R.string.archive_text_export_warning
        },extension))},
        confirmButton={TextButton(onClick={onExport()}){Text(stringResource(R.string.archive_text_export))}},
        dismissButton={TextButton(onClick={onCancel()}){Text(stringResource(R.string.archive_cancel))}})
}
