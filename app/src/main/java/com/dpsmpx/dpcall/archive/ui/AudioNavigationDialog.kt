// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

@Composable
internal fun AudioNavigationDialog(record:ArchiveRecording,positionMs:Int,durationMs:Int,rows:List<AudioBookmark>?,
    wave:AudioWaveform?,busy:Boolean,failed:Boolean,waveFailed:Boolean,onReload:()->Unit,onWaveform:()->Unit,
    onSave:(AudioBookmark?,AudioBookmarkDraft?)->Unit,onSeek:(Int)->Unit,
    onExport:(AudioExportRange,TranscriptExportFormat)->Unit,onDismiss:()->Unit,
    silence:SilenceMap?,silenceFailed:Boolean,onSilence:()->Unit){
    var editing by remember(record.id){mutableStateOf<AudioBookmark?>(null)}
    var naming by remember(record.id){mutableStateOf(false)}
    var deleting by remember(record.id){mutableStateOf<AudioBookmark?>(null)}
    var name by remember(record.id){mutableStateOf("")}
    var at by remember(record.id){mutableLongStateOf(0L)}
    var rangeOpen by remember(record.id){mutableStateOf(false)}
    AlertDialog(onDismissRequest=onDismiss,title={Text(stringResource(R.string.home_audio_navigation))},
        text={Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.home_audio_waveform_scope),style=MaterialTheme.typography.bodySmall)
            TextButton(enabled=!busy,onClick=onWaveform){Text(stringResource(R.string.home_audio_waveform))}
            if(waveFailed)Text(stringResource(R.string.home_audio_waveform_error),color=MaterialTheme.colorScheme.error)
            wave?.let{data->
                Text(stringResource(R.string.home_audio_waveform_hint),style=MaterialTheme.typography.bodySmall)
                if(data.observed.any{!it})Text(stringResource(R.string.home_audio_waveform_gaps),style=MaterialTheme.typography.bodySmall)
                val color=MaterialTheme.colorScheme.primary
                val cursor=MaterialTheme.colorScheme.tertiary
                Canvas(Modifier.fillMaxWidth().height(64.dp).pointerInput(data,busy,durationMs){
                    detectTapGestures{point->
                        if(!busy&&size.width>0){
                            val target=(point.x/size.width).coerceIn(0f,1f)*data.durationMs
                            onSeek(target.toLong().coerceIn(0,durationMs.toLong()).toInt())
                        }
                    }
                }){
                    val step=size.width/data.peaks.size
                    data.peaks.forEachIndexed{i,peak->
                        val x=(i+0.5f)*step;val half=peak/32768f*size.height/2f
                        if(data.observed[i]){
                            val h=half.coerceAtLeast(0.5f)
                            drawLine(color,Offset(x,size.height/2-h),Offset(x,size.height/2+h),strokeWidth=step.coerceAtLeast(1f))
                        }
                    }
                    val x=(positionMs.toDouble()/data.durationMs).coerceIn(0.0,1.0).toFloat()*size.width
                    drawLine(cursor,Offset(x,0f),Offset(x,size.height),strokeWidth=2f)
                }
            }
            TextButton(enabled=!busy&&DecodedWaveformAccumulator.supportedDuration(durationMs.toLong()),onClick=onSilence){Text(stringResource(R.string.home_silence_scan))}
            if(silenceFailed)Text(stringResource(R.string.home_silence_failed),color=MaterialTheme.colorScheme.error)
            silence?.let{Text(stringResource(R.string.home_silence_result,it.intervals.size),style=MaterialTheme.typography.bodySmall)}
            TextButton(enabled=!busy&&durationMs>0,onClick={rangeOpen=true}){Text(stringResource(R.string.home_range_export))}
            Text(stringResource(R.string.home_audio_bookmarks),style=MaterialTheme.typography.titleSmall)
            if(failed)Text(stringResource(R.string.home_audio_bookmark_error),color=MaterialTheme.colorScheme.error)
            if(rows==null)TextButton(enabled=!busy,onClick=onReload){Text(stringResource(R.string.home_audio_reload))}
            else{
                TextButton(enabled=!busy&&rows.size<AudioBookmarks.MAX_PER_RECORD,onClick={
                    editing=null;at=positionMs.toLong();name="";naming=true
                }){Text(stringResource(R.string.home_audio_bookmark_add))}
                if(rows.isEmpty())Text(stringResource(R.string.home_audio_bookmark_empty))
                LazyColumn(Modifier.heightIn(max=220.dp)){
                    items(rows,key={it.id}){row->
                        Text(row.name,style=MaterialTheme.typography.bodyMedium)
                        Row{
                            TextButton(enabled=!busy&&row.positionMs<=durationMs,onClick={onSeek(row.positionMs.toInt())}){
                                Text(archiveFormatTime(row.positionMs.toInt()))
                            }
                            TextButton(enabled=!busy,onClick={editing=row;at=row.positionMs;name=row.name;naming=true}){
                                Text(stringResource(R.string.archive_text_edit))
                            }
                            TextButton(enabled=!busy,onClick={deleting=row}){Text(stringResource(R.string.home_saved_templates_delete))}
                        }
                        HorizontalDivider()
                    }
                }
            }
        }},confirmButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
    if(rangeOpen)RangeExportDialog(record,positionMs,durationMs,busy,onExport,{rangeOpen=false})
    if(naming&&!busy)AlertDialog(onDismissRequest={naming=false},title={Text(stringResource(R.string.home_audio_bookmark_name))},
        text={OutlinedTextField(name,{name=it.take(AudioBookmarks.MAX_NAME_BYTES)},singleLine=true)},
        confirmButton={TextButton(enabled=rows!=null&&AudioBookmarks.validName(name)&&(editing==null||editing in rows.orEmpty())&&at in 0L..durationMs.toLong(),
            onClick={naming=false;onSave(editing,AudioBookmarkDraft(at,name));editing=null}){
            Text(stringResource(R.string.phone_contacts_save))
        }},dismissButton={TextButton(onClick={naming=false}){Text(stringResource(R.string.archive_cancel))}})
    deleting?.let{item->if(!busy)AlertDialog(onDismissRequest={deleting=null},
        text={Text(stringResource(R.string.home_audio_bookmark_delete,item.name))},
        confirmButton={TextButton(enabled=item in rows.orEmpty(),onClick={deleting=null;onSave(item,null)}){
            Text(stringResource(R.string.home_saved_templates_delete))
        }},dismissButton={TextButton(onClick={deleting=null}){Text(stringResource(R.string.archive_cancel))}})}
}
