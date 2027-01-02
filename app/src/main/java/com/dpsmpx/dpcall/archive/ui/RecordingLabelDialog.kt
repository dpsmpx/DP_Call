// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

@Composable internal fun RecordingLabelDialog(record:ArchiveRecording,value:RecordingLabel?,loaded:Boolean,busy:Boolean,
    failed:Boolean,suggestion:RecordingLabelSuggestionReport?,suggestionFinished:Boolean,suggestionFailed:Boolean,
    onSuggest:()->Unit,onOpenSource:(NoteEvidence)->Unit,onReload:()->Unit,onSave:(RecordingLabel?,RecordingLabelDraft?)->Unit,onDismiss:()->Unit){
    var title by remember(record.id,value?.revision,loaded){mutableStateOf(value?.draft?.title.orEmpty())}
    var tagText by remember(record.id,value?.revision,loaded){mutableStateOf(value?.draft?.tags?.joinToString("\n").orEmpty())}
    var deleting by remember(record.id,value?.revision){mutableStateOf(false)}
    val tags=tagText.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
    val valid=RecordingLabels.validDraft(title,tags)
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(R.string.home_recording_labels))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(record.displayName,style=MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.home_recording_labels_hint),style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.home_recording_labels_failed),color=MaterialTheme.colorScheme.error)
            if(!loaded)TextButton(enabled=!busy,onClick=onReload){Text(stringResource(R.string.home_audio_reload))}
            else{
                OutlinedTextField(title,{title=it.take(RecordingLabels.MAX_TITLE_BYTES)},singleLine=true,enabled=!busy,
                    label={Text(stringResource(R.string.home_recording_title))})
                OutlinedTextField(tagText,{tagText=it.take(RecordingLabels.MAX_TAGS*(RecordingLabels.MAX_TAG_BYTES+1))},
                    enabled=!busy,minLines=2,maxLines=5,label={Text(stringResource(R.string.home_recording_tags))})
                TextButton(enabled=!busy,onClick=onSuggest){Text(stringResource(R.string.home_recording_suggest))}
                if(suggestionFailed)Text(stringResource(R.string.home_recording_suggest_failed),color=MaterialTheme.colorScheme.error)
                if(suggestionFinished&&suggestion==null)Text(stringResource(R.string.home_recording_suggest_empty))
                if(suggestion!=null){
                    Text(stringResource(R.string.home_recording_suggest_hint),style=MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.home_recording_suggest_coverage,suggestion.scannedSegments,
                        suggestion.totalSegments,suggestion.skippedLong),style=MaterialTheme.typography.bodySmall)
                    if(suggestion.limited||suggestion.skippedLong>0)
                        Text(stringResource(R.string.archive_notes_limited),style=MaterialTheme.typography.bodySmall)
                    if(suggestion.draft.title.isNotBlank())Text(suggestion.draft.title,style=MaterialTheme.typography.titleSmall)
                    suggestion.titleSource?.let{RecordingLabelEvidence(it,busy,onOpenSource)}
                    for(tag in suggestion.tagSources){
                        Text(stringResource(R.string.home_recording_suggest_tag_source,tag.tag,tag.observedSegments),
                            style=MaterialTheme.typography.titleSmall)
                        RecordingLabelEvidence(tag.source,busy,onOpenSource)
                    }
                    TextButton(enabled=!busy,onClick={title=suggestion.draft.title;tagText=suggestion.draft.tags.joinToString("\n")}){
                        Text(stringResource(R.string.home_recording_suggest_apply))
                    }
                }
                if(value!=null)TextButton(enabled=!busy,onClick={deleting=true}){
                    Text(stringResource(R.string.home_saved_templates_delete))
                }
            }
        }},confirmButton={TextButton(enabled=loaded&&!busy&&valid,onClick={onSave(value,RecordingLabelDraft(title,tags))}){
            Text(stringResource(R.string.phone_contacts_save))
        }},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.close))}})
    if(deleting&&value!=null&&!busy)DpDialog(onDismissRequest={deleting=false},
        text={Text(stringResource(R.string.home_recording_labels_delete))},
        confirmButton={TextButton(onClick={deleting=false;onSave(value,null)}){
            Text(stringResource(R.string.home_saved_templates_delete))
        }},dismissButton={TextButton(onClick={deleting=false}){Text(stringResource(R.string.archive_cancel))}})
}

@Composable private fun RecordingLabelEvidence(source:NoteEvidence,busy:Boolean,onOpen:(NoteEvidence)->Unit){
    Text(source.quote,style=MaterialTheme.typography.bodySmall)
    TextButton(enabled=!busy,onClick={onOpen(source)}){
        Text(stringResource(R.string.home_recording_suggest_open_source,source.startMs))
    }
}
