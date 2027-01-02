// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.util.Locale

@Composable internal fun RangeExportDialog(record:ArchiveRecording,positionMs:Int,durationMs:Int,busy:Boolean,
    onExport:(AudioExportRange,TranscriptExportFormat)->Unit,onDismiss:()->Unit){
    var start by remember(record.id){mutableStateOf("0")}
    var end by remember(record.id){mutableStateOf(durationMs.toString())}
    var format by remember(record.id){mutableStateOf(TranscriptExportFormat.TXT)}
    var menu by remember{mutableStateOf(false)}
    val a=start.toLongOrNull();val b=end.toLongOrNull()
    val valid=a!=null&&b!=null&&a>=0&&b>a&&b<=durationMs.toLong()
    DpDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(R.string.home_range_export))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.home_range_notice),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(start,{start=it.filter{ch->ch in '0'..'9'}.take(10)},enabled=!busy,singleLine=true,
                label={Text(stringResource(R.string.home_range_start))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            TextButton(enabled=!busy,onClick={start=positionMs.toString()}){Text(stringResource(R.string.home_range_current))}
            OutlinedTextField(end,{end=it.filter{ch->ch in '0'..'9'}.take(10)},enabled=!busy,singleLine=true,
                label={Text(stringResource(R.string.home_range_end))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            TextButton(enabled=!busy,onClick={end=positionMs.toString()}){Text(stringResource(R.string.home_range_current))}
            Box{
                OutlinedButton(enabled=!busy,onClick={menu=true}){Text(format.extension.uppercase(Locale.ROOT))}
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    TranscriptExportFormat.entries.forEach{f->
                        DropdownMenuItem(text={Text(f.extension.uppercase(Locale.ROOT))},onClick={format=f;menu=false})
                    }
                }
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        }},confirmButton={TextButton(enabled=valid&&!busy,onClick={
            onExport(AudioExportRange(requireNotNull(a),requireNotNull(b)),format)
        }){Text(stringResource(R.string.archive_text_export))}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.archive_cancel))}})
}
