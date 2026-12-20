// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ArchiveRecording
import com.dpsmpx.dpcall.archive.tasks.*
import java.time.LocalDate
import java.util.Date

/** Foreground UI only. Authorization, reminders, edits and playback stay in activity. */
@Composable
internal fun ArchiveTaskPanel(
    modifier: Modifier,
    taskLedger:PrivateTaskLedger,rows:List<ArchiveRecording>,busy:Boolean,
    remindersEnabled:Boolean,confirmReminders:Boolean,evidenceReview:TaskEvidenceReview?,removeTaskId:String?,
    onConfirmReminders:(Boolean)->Unit,onToggleReminders:(Boolean)->Unit,
    onNewTask:()->Unit,onEdit:(PrivateEditorRequest)->Unit,onToggleDone:(String,Boolean)->Unit,
    onRemoveTarget:(String?)->Unit,onRemove:(String)->Unit,onCheckEvidence:(String)->Unit,
    onCloseReview:()->Unit,onPlay:(ArchiveRecording,Long)->Unit
){
    var taskQuery by remember { mutableStateOf("") }
    var includeDone by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf<CallTaskKind?>(null) }
    var taskSort by remember { mutableStateOf(TaskSort.DUE) }
    if(confirmReminders) AlertDialog(onDismissRequest={onConfirmReminders(false)},
        title={Text(stringResource(R.string.archive_reminder_enable))},text={Text(stringResource(R.string.archive_reminder_consent))},
        confirmButton={TextButton(onClick={onConfirmReminders(false);onToggleReminders(true)}){Text(stringResource(R.string.archive_task_save))}},
        dismissButton={TextButton(onClick={onConfirmReminders(false)}){Text(stringResource(R.string.close))}})
    val visible=remember(taskLedger,taskQuery,includeDone,taskSort,kind) {
        taskLedger.search(taskQuery,includeDone,taskSort,kind)
    }
    val markCounts=remember(taskLedger) { taskLedger.marks.groupingBy { it.taskId }.eachCount() }
    Row {
        Checkbox(checked=remindersEnabled,enabled=!busy,onCheckedChange={if(it) onConfirmReminders(true) else onToggleReminders(false)})
        Text(stringResource(R.string.archive_reminder_enable),modifier=Modifier.padding(top=12.dp))
    }
    OutlinedTextField(taskQuery,{taskQuery=it.take(256)},Modifier.fillMaxWidth(),singleLine=true,
        label={ Text(stringResource(R.string.archive_search)) })
    FilterChip(selected=includeDone,onClick={includeDone=!includeDone},label={Text(stringResource(R.string.archive_tasks_done))})
    Button(enabled=!busy,onClick={
        onNewTask()
    }) { Text(stringResource(R.string.archive_task_new)) }
    PrivateChoice(stringResource(R.string.archive_task_kind),kind,listOf(null)+CallTaskKind.entries,
        {stringResource(it?.let(::archiveTaskKindLabel)?:R.string.archive_task_kind_all)}) {kind=it}
    PrivateChoice(stringResource(R.string.archive_task_sort),taskSort,TaskSort.entries.toList(),
        {stringResource(taskSortRes(it))}) {taskSort=it}
    if(visible.isEmpty())Text(stringResource(R.string.archive_tasks_empty))
    LazyColumn(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        items(visible,key={it.task.id}) { row ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(row.task.title)
                    Text(stringResource(archiveTaskKindLabel(row.kind)),style=MaterialTheme.typography.bodySmall)
                    if(row.task.note.isNotBlank()) Text(row.task.note,maxLines=3)
                    row.task.date?.let { date -> Text(date.toString()+(row.task.time?.let { " · " + it.toString() } ?: ""),
                        color=if(!row.task.done && date<LocalDate.now()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                    if(row.task.permanent) Text(stringResource(R.string.archive_task_marks,markCounts[row.task.id] ?: 0))
                    taskLedger.plannedReminder(row,java.time.ZoneId.systemDefault(),java.time.Instant.now())?.let {
                        Text(stringResource(R.string.archive_task_planned,java.text.DateFormat.getDateTimeInstance().format(Date(it.at.toEpochMilli()))),style=MaterialTheme.typography.bodySmall)
                    }
                    Row {
                        TextButton(enabled=!busy,onClick={
                            onToggleDone(row.task.id,row.task.done)
                        }) {
                            Text(stringResource(when {
                                row.task.done -> R.string.archive_task_reopen
                                row.kind==CallTaskKind.OPEN_QUESTION && !row.task.permanent && row.task.repeat==TaskRepeat.None ->
                                    R.string.archive_question_resolve
                                else -> R.string.archive_task_complete
                            }))
                        }
                        TextButton(enabled=!busy,onClick={onEdit(PrivateEditorRequest(row.task,row.kind,existing=true))}) { Text(stringResource(R.string.archive_task_edit)) }
                        TextButton(enabled=!busy,onClick={onRemoveTarget(row.task.id)}) { Text(stringResource(R.string.archive_task_remove)) }
                    }
                    row.evidence?.let { evidence ->
                        TextButton(enabled=!busy,onClick={onCheckEvidence(row.task.id)}){Text(stringResource(R.string.archive_evidence_check))}
                        rows.firstOrNull { it.id==evidence.recordingId }?.let { record ->
                            TextButton(enabled=!busy,onClick={onPlay(record,evidence.startMs)}) {
                                Text(archiveFormatTime(evidence.startMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())+" · "+stringResource(R.string.archive_play))
                            }
                        }
                    }
                }
            }
        }
    }
    evidenceReview?.let{review->
        AlertDialog(onDismissRequest={onCloseReview()},title={Text(stringResource(R.string.archive_evidence_check))},
            text={Column(Modifier.verticalScroll(rememberScrollState())){
                Text(stringResource(when(review.status){
                    TaskEvidenceStatus.CURRENT->R.string.archive_evidence_current
                    TaskEvidenceStatus.CHANGED->R.string.archive_evidence_changed
                    TaskEvidenceStatus.MISSING->R.string.archive_evidence_missing
                    TaskEvidenceStatus.LEGACY->R.string.archive_evidence_legacy
                    TaskEvidenceStatus.AMBIGUOUS->R.string.archive_evidence_ambiguous
                    TaskEvidenceStatus.UNAVAILABLE->R.string.archive_evidence_unavailable
                }))
                review.quote?.let{Text(it)}
            }},confirmButton={TextButton(onClick={onCloseReview()}){Text(stringResource(R.string.close))}})
    }
    removeTaskId?.let { id ->
        AlertDialog(onDismissRequest={onRemoveTarget(null)},
            title={Text(stringResource(R.string.archive_task_remove))},
            text={Text(stringResource(R.string.archive_task_remove_confirm))},
            confirmButton={TextButton(onClick={onRemoveTarget(null);onRemove(id)}) {Text(stringResource(R.string.archive_task_remove))}},
            dismissButton={TextButton(onClick={onRemoveTarget(null)}) {Text(stringResource(R.string.close))}})
    }
}
