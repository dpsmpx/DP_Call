// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

internal fun noteLabel(kind:NoteKind)=when(kind){
    NoteKind.SUMMARY->R.string.archive_notes_summary
    NoteKind.DETAIL->R.string.home_analysis_outline
    NoteKind.DECISION->R.string.archive_notes_decisions
    NoteKind.PROMISE->R.string.archive_notes_promises
    NoteKind.REQUEST->R.string.archive_notes_requests
    NoteKind.QUESTION->R.string.archive_notes_questions
    NoteKind.OPEN_QUESTION->R.string.archive_notes_open_questions
    NoteKind.DATE->R.string.archive_notes_dates
    NoteKind.AMOUNT->R.string.archive_notes_amounts
    NoteKind.ADDRESS->R.string.archive_notes_addresses
    NoteKind.KEYWORD->R.string.archive_notes_keywords
    NoteKind.PERSON->R.string.home_analysis_person
    NoteKind.ORGANIZATION->R.string.home_analysis_organization
}

@Composable
internal fun ConversationNotesDialog(report:ConversationNotes?,running:Boolean,sourceChanged:Boolean,
    saved:List<SavedAnalysisTemplate>?,savedFailed:Boolean,onRefresh:()->Unit,
    onSave:(SavedAnalysisTemplate?,AnalysisTemplateDraft?)->Unit,
    onAnalyze:(ConversationAnalysisTemplate)->Unit,onClear:()->Unit,onOpen:(ConversationNote)->Unit,
    onReviewQuestion:(ConversationNote)->Unit,
    onExport:(ConversationAnalysisTemplate,ConversationNotes,TranscriptExportFormat)->Unit,
    onCancel:()->Unit,onDismiss:()->Unit,
    localReply: LocalReply? = null, onReview: (ConversationAnalysisTemplate, LocalLanguageModel) -> Unit){
    var selected by remember{mutableStateOf(ConversationAnalysisTemplate.ALL.kinds)}
    var kind by remember(report){mutableStateOf<NoteKind?>(null)}
    var menu by remember{mutableStateOf(false)}
    var savedMenu by remember{mutableStateOf(false)}
    var exportMenu by remember{mutableStateOf(false)}
    var editing by remember{mutableStateOf<SavedAnalysisTemplate?>(null)}
    var naming by remember{mutableStateOf(false)}
    var deleting by remember{mutableStateOf<SavedAnalysisTemplate?>(null)}
    var name by remember{mutableStateOf("")}
    val current=editing?.takeIf{it in saved.orEmpty()}
    fun select(kinds:Set<NoteKind>){selected=kinds;onClear()}
    val scroll=key(report==null){rememberScrollState()}
    val filtered=remember(report,kind){report?.notes.orEmpty().filter{kind==null||it.kind==kind}}
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.archive_notes_title))},
        text={Column(Modifier.verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(stringResource(R.string.archive_notes_notice),style=MaterialTheme.typography.bodySmall)
            if(selected.any{it==NoteKind.PERSON||it==NoteKind.ORGANIZATION})Text(stringResource(R.string.home_analysis_entities_notice),style=MaterialTheme.typography.bodySmall)
            if(NoteKind.DETAIL in selected)Text(stringResource(R.string.home_analysis_outline_notice,
                RussianConversationNotes.DETAIL_SLOTS),style=MaterialTheme.typography.bodySmall)
            if(report?.notes?.any{it.kind==NoteKind.OPEN_QUESTION}==true)
                Text(stringResource(R.string.archive_notes_open_notice),style=MaterialTheme.typography.bodySmall)
            if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(sourceChanged)Text(stringResource(R.string.home_search_source_changed),color=MaterialTheme.colorScheme.error)
            if(report==null){
                Text(stringResource(R.string.home_analysis_template_hint),style=MaterialTheme.typography.bodySmall)
                if(savedFailed)Text(stringResource(R.string.home_saved_templates_error),color=MaterialTheme.colorScheme.error)
                if(saved==null)TextButton(enabled=!running,onClick=onRefresh){
                    Text(stringResource(R.string.home_saved_templates_reload))
                }else{
                    Box{
                        OutlinedButton(enabled=!running&&saved.isNotEmpty(),onClick={savedMenu=true}){
                            Text(stringResource(R.string.home_saved_templates_count,saved.size))
                        }
                        DropdownMenu(expanded=savedMenu,onDismissRequest={savedMenu=false}){
                            saved.forEach{item->
                                DropdownMenuItem(text={Text(item.name)},onClick={
                                    editing=item;select(item.kinds);savedMenu=false
                                })
                            }
                        }
                    }
                    current?.let{Text(it.name,style=MaterialTheme.typography.titleSmall)}
                    ActionFlow {
                        TextButton(enabled=!running&&selected.isNotEmpty()&&saved.size<SavedAnalysisTemplates.MAX_TEMPLATES,
                            onClick={editing=null;name="";naming=true}){
                            Text(stringResource(R.string.home_saved_templates_new))
                        }
                        TextButton(enabled=!running&&selected.isNotEmpty()&&current!=null,onClick={
                            name=current?.name.orEmpty();naming=true
                        }){Text(stringResource(R.string.phone_contacts_save))}
                        TextButton(enabled=!running&&current!=null,onClick={deleting=current}){
                            Text(stringResource(R.string.home_saved_templates_delete))
                        }
                    }
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.ALL.kinds)}){
                    Text(stringResource(R.string.home_analysis_all))
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.COMMITMENTS.kinds)}){
                    Text(stringResource(R.string.home_analysis_commitments))
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.DETAILS.kinds)}){
                    Text(stringResource(R.string.home_analysis_details))
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.OUTLINE.kinds)}){
                    Text(stringResource(R.string.home_analysis_outline))
                }
                TextButton(enabled=!running,onClick={select(ConversationAnalysisTemplate.ENTITIES.kinds)}){
                    Text(stringResource(R.string.home_analysis_entities))
                }
                Column{
                    NoteKind.entries.forEach{item->
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(checked=item in selected,enabled=!running,onCheckedChange={checked->
                                select(if(checked)selected+item else selected-item)
                            })
                            Text(stringResource(noteLabel(item)))
                        }
                    }
                }
            }else{
                Text(stringResource(R.string.archive_notes_coverage,report.scannedSegments,report.totalSegments,report.skippedLong),style=MaterialTheme.typography.bodySmall)
                if(report.limited||report.skippedLong>0)Text(stringResource(R.string.archive_notes_limited),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                AgreementPanel(report, running, localReply,
                    onReview = { model -> onReview(ConversationAnalysisTemplate(selected), model) }, onOpen = onOpen)
                Box{
                    OutlinedButton(enabled=!running,onClick={menu=true}){
                        Text(stringResource(kind?.let(::noteLabel)?:R.string.home_analysis_all))
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text(stringResource(R.string.home_analysis_all))},onClick={kind=null;menu=false})
                        selected.sortedBy{it.ordinal}.forEach{item->
                            DropdownMenuItem(text={Text(stringResource(noteLabel(item))+" ("+report.notes.count{it.kind==item}+")")},
                                onClick={kind=item;menu=false})
                        }
                    }
                }
                Box{
                    TextButton(enabled=!running&&report.notes.isNotEmpty(),onClick={exportMenu=true}){
                        Text(stringResource(R.string.home_analysis_export))
                    }
                    DropdownMenu(expanded=exportMenu,onDismissRequest={exportMenu=false}){
                        TranscriptExportFormat.analysisFormats.forEach{format->
                            DropdownMenuItem(text={Text(format.extension.uppercase(java.util.Locale.ROOT))},onClick={
                                exportMenu=false;onExport(ConversationAnalysisTemplate(selected),report,format)
                            })
                        }
                    }
                }
                if(filtered.isEmpty())Text(stringResource(R.string.archive_notes_empty))
                LazyColumn(Modifier.heightIn(max=300.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    itemsIndexed(filtered,key={index,_->index}){_,note->
                        Column{
                            Text(stringResource(noteLabel(note.kind)),style=MaterialTheme.typography.labelMedium)
                            note.keyword?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                            Text(note.evidence.quote)
                            TextButton(enabled=!running,onClick={onOpen(note)}){
                                Text(stringResource(R.string.archive_notes_play_at,note.evidence.startMs/1000))
                            }
                            if(note.kind==NoteKind.OPEN_QUESTION){
                                TextButton(enabled=!running,onClick={onReviewQuestion(note)}){
                                    Text(stringResource(R.string.archive_question_to_tasks))
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }},
        confirmButton={
            if(report!=null)TextButton(enabled=!running,onClick=onClear){Text(stringResource(R.string.home_analysis_change))}
            else TextButton(enabled=!running&&selected.isNotEmpty(),onClick={onAnalyze(ConversationAnalysisTemplate(selected))}){
                Text(stringResource(R.string.archive_find))
            }
        },dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
    if(naming&&!running){
        val expected=current
        DpDialog(onDismissRequest={naming=false},title={Text(stringResource(R.string.home_saved_templates_name))},
            text={OutlinedTextField(name,{name=it.take(SavedAnalysisTemplates.MAX_NAME_BYTES)},singleLine=true,
                label={Text(stringResource(R.string.home_saved_templates_name))})},
            confirmButton={TextButton(enabled=SavedAnalysisTemplates.validName(name)&&selected.isNotEmpty()&&saved!=null&&
                (editing==null||expected!=null)&&saved.none{it.id!=expected?.id&&SavedAnalysisTemplates.nameKey(it.name)==SavedAnalysisTemplates.nameKey(name)},
                onClick={naming=false;onSave(expected,AnalysisTemplateDraft(name,selected));editing=null}){
                Text(stringResource(R.string.phone_contacts_save))
            }},dismissButton={TextButton(onClick={naming=false}){Text(stringResource(R.string.archive_cancel))}})
    }
    deleting?.let{item->
        if(!running)DpDialog(onDismissRequest={deleting=null},
            text={Text(stringResource(R.string.home_saved_templates_confirm_delete,item.name))},
            confirmButton={TextButton(enabled=item in saved.orEmpty(),onClick={deleting=null;editing=null;onSave(item,null)}){
                Text(stringResource(R.string.home_saved_templates_delete))
            }},dismissButton={TextButton(onClick={deleting=null}){Text(stringResource(R.string.archive_cancel))}})
    }
}
