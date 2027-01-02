// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalContext
import com.dpsmpx.dpcall.archive.platform.LocalInference
import com.dpsmpx.dpcall.archive.platform.LocalLlmModelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

@Composable
internal fun ConversationQuestionDialog(report:QuestionReport?,running:Boolean,failed:Boolean,
    localReply:LocalReply?, onLocal:(String,LocalLanguageModel)->Unit,
    onQuery:(String)->Unit,onClear:()->Unit,onCancel:()->Unit,onPlay:(Long)->Unit,onDismiss:()->Unit){
    val context = LocalContext.current
    val supported = remember { LocalInference.supported() }
    val available = availableLocalModels(supported)
    ConversationQuestionContent(report, running, failed, localReply, supported, available,
        onLocal, onQuery, onClear, onCancel, onPlay, onDismiss,
        onModels = { context.startActivity(Intent(context, LocalLlmModelsActivity::class.java)) })
}

@Composable
internal fun ConversationQuestionContent(
    report: QuestionReport?, running: Boolean, failed: Boolean, localReply: LocalReply?,
    supported: Boolean, available: List<LocalLanguageModel>, onLocal: (String, LocalLanguageModel) -> Unit,
    onQuery: (String) -> Unit, onClear: () -> Unit, onCancel: () -> Unit, onPlay: (Long) -> Unit,
    onDismiss: () -> Unit, onModels: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!running)onDismiss()},title={Text(stringResource(R.string.archive_question_title))},
        text={LazyColumn(verticalArrangement=Arrangement.spacedBy(6.dp)){
            item {
                Text(stringResource(R.string.archive_question_notice),style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(query,{query=it.take(RussianQuestionRetriever.MAX_QUERY);onClear()},enabled=!running,
                    modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.archive_question_input))},maxLines=3)
                if(running)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(failed)Text(stringResource(R.string.archive_question_failed),color=MaterialTheme.colorScheme.error)
            }
            item {
                if (!supported) Text(stringResource(R.string.llm_unsupported), style = MaterialTheme.typography.bodySmall)
                else {
                    Text(stringResource(R.string.llm_consent), style = MaterialTheme.typography.bodySmall)
                    available.forEach { model ->
                        OutlinedButton(enabled = !running && query.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                            onClick = { onLocal(query, model) }) {
                            Text(stringResource(R.string.llm_ask, model.title))
                        }
                    }
                    TextButton(enabled = !running, onClick = onModels) { Text(stringResource(R.string.archive_llm_models)) }
                }
            }
            localReply?.let { reply ->
                item {
                    Text(reply.model.title, style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(reply.message))
                    if (reply.supplied > 0) Text(stringResource(R.string.llm_coverage, reply.supplied, reply.omitted),
                        style = MaterialTheme.typography.bodySmall)
                }
                itemsIndexed(reply.quotes) { _, quote ->
                    Text(quote.quote)
                    TextButton(enabled = !running, onClick = { onPlay(quote.startMs) }) {
                        Text(stringResource(R.string.archive_notes_play_at, quote.startMs / 1000))
                    }
                    HorizontalDivider()
                }
            }
            report?.let{result->
                item {
                    Text(stringResource(R.string.archive_notes_coverage,result.scannedSegments,result.totalSegments,result.skippedLong),style=MaterialTheme.typography.bodySmall)
                    if(result.limited)Text(stringResource(R.string.archive_notes_limited),style=MaterialTheme.typography.bodySmall)
                    if(!result.usableQuery)Text(stringResource(R.string.archive_question_refine))
                    else if(result.matches.isEmpty())Text(stringResource(R.string.archive_question_no_match))
                }
                itemsIndexed(result.matches,key={index,_->index}){_,match->
                    Column{
                        Text(stringResource(R.string.archive_question_coverage,match.matchedTerms,match.totalTerms,match.exactTerms),style=MaterialTheme.typography.labelMedium)
                        Text(match.evidence.quote)
                        TextButton(enabled=!running,onClick={onPlay(match.evidence.startMs)}){
                            Text(stringResource(R.string.archive_notes_play_at,match.evidence.startMs/1000))
                        }
                        HorizontalDivider()
                    }
                }
            }
        }},confirmButton={
            TextButton(enabled=!running&&query.isNotBlank(),onClick={onQuery(query)}){
                Text(stringResource(R.string.archive_question_find))
            }
        },dismissButton={TextButton(onClick=if(running)onCancel else onDismiss){
            Text(stringResource(if(running)R.string.archive_cancel else R.string.close))
        }})
}

@Composable
internal fun availableLocalModels(supported: Boolean): List<LocalLanguageModel> {
    val context = LocalContext.current
    var available by remember(supported) { mutableStateOf(emptyList<LocalLanguageModel>()) }
    LaunchedEffect(supported) {
        if (supported) available = withContext(Dispatchers.IO) {
            runCatching { LocalLlmModelRepository(context).inspect().filterValues {
                it.state == ModelFileState.PRESENT_UNVERIFIED || it.state == ModelFileState.VERIFIED
            }.keys.toList() }.getOrDefault(emptyList())
        }
    }
    return available
}
