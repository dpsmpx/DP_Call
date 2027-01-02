// SPDX-License-Identifier: GPL-3.0-only
// Editor pattern and recurrence mapping adapted from DP Clock TasksUi.kt.
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.tasks.*
import java.time.LocalDate
import java.time.LocalTime

internal data class PrivateEditorRequest(val initial: Task, val kind: CallTaskKind,
    val existing: Boolean = false, val proposal: TaskProposal? = null)

private fun repeatRes(kind:RepeatKind):Int=when(kind) {
    RepeatKind.NONE -> R.string.archive_repeat_none
    RepeatKind.DAILY -> R.string.archive_repeat_daily
    RepeatKind.WEEKLY -> R.string.archive_repeat_weekly
    RepeatKind.MONTHLY -> R.string.archive_repeat_monthly
    RepeatKind.YEARLY -> R.string.archive_repeat_yearly
}
internal fun taskSortRes(sort:TaskSort):Int=when(sort) {
    TaskSort.DUE -> R.string.archive_sort_due
    TaskSort.ELAPSED -> R.string.archive_sort_elapsed
    TaskSort.NAME -> R.string.archive_sort_name
    TaskSort.URGENCY -> R.string.archive_task_urgency
    TaskSort.DIFFICULTY -> R.string.archive_task_difficulty
}
private fun levelRes(level:TaskLevel):Int=when(level) {
    TaskLevel.NONE -> R.string.archive_repeat_none
    TaskLevel.LOW -> R.string.archive_level_low
    TaskLevel.MEDIUM -> R.string.archive_level_medium
    TaskLevel.HIGH -> R.string.archive_level_high
}
@Composable
internal fun <T> PrivateChoice(label:String,value:T,options:List<T>,name:@Composable (T)->String,onChange:(T)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={expanded=true},modifier=Modifier.fillMaxWidth()) { Text(label+": "+name(value)) }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
            for(option in options) DropdownMenuItem(text={Text(name(option))},onClick={expanded=false;onChange(option)})
        }
    }
}

/** No rememberSaveable: private form is destroyed when the archive locks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivateTaskEditor(request:PrivateEditorRequest,onDismiss:()->Unit,onSave:(TaskDraft,CallTaskKind)->Unit) {
    var draft by remember(request) { mutableStateOf(TaskDraft.from(request.initial)) }
    var kind by remember(request) { mutableStateOf(request.kind) }
    var dateText by remember(request) { mutableStateOf(request.initial.date?.toString().orEmpty()) }
    var timeText by remember(request) { mutableStateOf(request.initial.time?.toString().orEmpty()) }
    val date=remember(dateText){runCatching{LocalDate.parse(dateText.trim())}.getOrNull()?.takeIf{it.year in 1900..9999}}
    val time=remember(timeText){runCatching{LocalTime.parse(timeText.trim())}.getOrNull()}
    val dateError=!draft.permanent && dateText.isNotBlank() && date==null
    val timeError=!draft.permanent && timeText.isNotBlank() && (time==null || date==null)
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                TopAppBar(title={Text(stringResource(if(request.existing) R.string.archive_task_edit else R.string.archive_task_confirm))},
                    navigationIcon={IconButton(onClick=onDismiss){Icon(Icons.Default.Close, stringResource(R.string.close))}},
                    actions={TextButton(enabled=draft.title.isNotBlank()&&!dateError&&!timeError,
                        onClick={onSave(draft.copy(date=date,time=time),kind)}){Text(stringResource(R.string.archive_task_save))}})
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(request.proposal?.kind==CallTaskKind.OPEN_QUESTION)
                        Text(stringResource(R.string.archive_notes_open_notice),style=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(draft.title,{draft=draft.copy(title=it.take(Task.MAX_TITLE))},Modifier.fillMaxWidth(),
                        label={Text(stringResource(R.string.archive_task_title))},maxLines=3)
                    OutlinedTextField(draft.note,{draft=draft.copy(note=it.take(Task.MAX_NOTE))},Modifier.fillMaxWidth(),
                        label={Text(stringResource(R.string.archive_task_note))},minLines=2,maxLines=5)
                    PrivateChoice(stringResource(R.string.archive_task_kind),kind,CallTaskKind.entries.toList(),{stringResource(archiveTaskKindLabel(it))}){kind=it}
                    if(!request.existing) Row {
                        Checkbox(checked=draft.permanent,onCheckedChange={draft=draft.copy(permanent=it)})
                        Text(stringResource(R.string.archive_task_permanent),modifier=Modifier.padding(top=12.dp))
                    }
                    if(!draft.permanent) {
                        OutlinedTextField(dateText,{dateText=it.take(10)},Modifier.fillMaxWidth(),singleLine=true,
                            label={Text(stringResource(R.string.archive_task_date))},isError=dateError)
                        ActionFlow {
                            TextButton(onClick={dateText=LocalDate.now().toString()}){Text(stringResource(R.string.archive_task_today))}
                            TextButton(onClick={dateText=LocalDate.now().plusDays(1).toString()}){Text(stringResource(R.string.archive_task_tomorrow))}
                            TextButton(onClick={dateText="";timeText=""}){Text(stringResource(R.string.archive_repeat_none))}
                        }
                        if(date!=null) {
                            OutlinedTextField(timeText,{timeText=it.take(12)},Modifier.fillMaxWidth(),singleLine=true,
                                label={Text(stringResource(R.string.archive_task_time))},isError=timeError)
                            PrivateChoice(stringResource(R.string.archive_task_repeat),draft.repeat,RepeatKind.entries.toList(),
                                {stringResource(repeatRes(it))}){draft=draft.copy(repeat=it)}
                            PrivateChoice(stringResource(R.string.archive_task_reminder),draft.reminder,listOf<Int?>(null)+TaskRules.REMINDERS,
                                {if(it==null) stringResource(R.string.archive_repeat_none) else stringResource(R.string.archive_task_minutes_before,it)}){draft=draft.copy(reminder=it)}
                        }
                    } else {
                        Row {
                            Checkbox(checked=draft.remindLate,onCheckedChange={draft=draft.copy(remindLate=it)})
                            Text(stringResource(R.string.archive_task_late),modifier=Modifier.padding(top=12.dp))
                        }
                        PrivateChoice(stringResource(R.string.archive_task_reminder),draft.remindAfterDays,listOf<Int?>(null)+TaskHistory.AFTER_DAYS,
                            {if(it==null) stringResource(R.string.archive_repeat_none) else stringResource(R.string.archive_task_days_after,it)}){draft=draft.copy(remindAfterDays=it)}
                    }
                    Text(stringResource(R.string.archive_task_reminder_notice),style=MaterialTheme.typography.bodySmall)
                    PrivateChoice(stringResource(R.string.archive_task_urgency),draft.urgency,TaskLevel.entries.toList(),{stringResource(levelRes(it))}){draft=draft.copy(urgency=it)}
                    PrivateChoice(stringResource(R.string.archive_task_difficulty),draft.difficulty,TaskLevel.entries.toList(),{stringResource(levelRes(it))}){draft=draft.copy(difficulty=it)}
                }
            }
        }
    }
}
