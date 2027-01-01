// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.LocalInference

@Composable
internal fun AgreementPanel(
    report: ConversationNotes, running: Boolean, reply: LocalReply?,
    onReview: (LocalLanguageModel) -> Unit, onOpen: (ConversationNote) -> Unit
) {
    val sources = remember(report) { report.agreementSources() }
    if (sources.isEmpty() || !remember { LocalInference.supported() }) return
    var expanded by remember(report) { mutableStateOf(false) }
    FilterChip(selected = expanded, enabled = !running, onClick = { expanded = !expanded },
        label = { Text(stringResource(R.string.agreements_title)) })
    if (!expanded) return
    val context = LocalContext.current
    AgreementReview(sources, availableLocalModels(true), running, reply, onReview, onOpen) {
        context.startActivity(Intent(context, LocalLlmModelsActivity::class.java))
    }
}

@Composable
internal fun AgreementReview(
    sources: List<ConversationNote>, models: List<LocalLanguageModel>, running: Boolean, reply: LocalReply?,
    onReview: (LocalLanguageModel) -> Unit, onOpen: (ConversationNote) -> Unit, onModels: () -> Unit
) {
    Text(stringResource(R.string.agreements_info), style = MaterialTheme.typography.bodySmall)
    if (models.isEmpty()) {
        TextButton(enabled = !running, onClick = onModels) { Text(stringResource(R.string.archive_llm_models)) }
    }
    models.forEach { model ->
        OutlinedButton(enabled = !running, modifier = Modifier.fillMaxWidth(), onClick = { onReview(model) }) {
            Text(stringResource(R.string.llm_ask, model.title))
        }
    }
    reply?.let {
        Text(it.model.title, style = MaterialTheme.typography.labelLarge)
        Text(stringResource(it.message))
        if (it.supplied + it.omitted > 0) Text(stringResource(R.string.llm_coverage, it.supplied, it.omitted),
            style = MaterialTheme.typography.bodySmall)
        it.quotes.forEach { quote ->
            val note = sources.firstOrNull { source -> source.evidence == quote } ?: return@forEach
            Text(stringResource(noteLabel(note.kind)), style = MaterialTheme.typography.labelMedium)
            Text(quote.quote)
            TextButton(enabled = !running, onClick = { onOpen(note) }) {
                Text(stringResource(R.string.archive_notes_play_at, quote.startMs / 1000))
            }
        }
    }
    HorizontalDivider()
}
