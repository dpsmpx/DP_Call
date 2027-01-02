// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.CancellationException

@Composable
internal fun CommunicationTopicsDialog(
    window: CommunicationWindow,
    period: CommunicationPeriod,
    analyze: suspend (CommunicationWindow) -> CommunicationTopicReport,
    onDismiss: () -> Unit
) {
    var report by remember(window) { mutableStateOf<CommunicationTopicReport?>(null) }
    var failed by remember(window) { mutableStateOf(false) }
    val scroll = remember(window) { ScrollState(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { onDismiss() }
    LaunchedEffect(window) {
        try {
            report = analyze(window)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }

    val running = report == null && !failed
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_topics_title)) },
        text = {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (period.days > 0) Text(stringResource(R.string.archive_stats_period, period.days))
                Text(stringResource(R.string.archive_topics_notice), style = MaterialTheme.typography.bodySmall)
                if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(R.string.archive_topics_error), color = MaterialTheme.colorScheme.error)
                report?.let { result ->
                    Text(stringResource(R.string.archive_topics_coverage, result.coveredEvents, result.selectedEvents),
                        style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.archive_topics_files, result.visitedRecordings, result.eligibleRecordings,
                        result.missingText, result.readFailures), style = MaterialTheme.typography.bodySmall)
                    if (result.metadataFailures > 0) Text(stringResource(R.string.archive_topics_metadata,
                        result.metadataFailures), color = MaterialTheme.colorScheme.error)
                    if (result.peerUnavailable) Text(stringResource(R.string.home_contact_context_peer_unavailable),
                        color = MaterialTheme.colorScheme.error)
                    if (result.limited) Text(stringResource(R.string.archive_topics_limit),
                        color = MaterialTheme.colorScheme.primary)
                    if (result.topics.isEmpty()) Text(stringResource(R.string.archive_topics_empty))
                    var expanded by remember(result) { mutableStateOf<String?>(null) }
                    for (topic in result.topics) {
                        HorizontalDivider()
                        val open = expanded == topic.term
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(topic.term, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.archive_stats_total, topic.events))
                        }
                        TextButton(onClick = { expanded = if (open) null else topic.term }) {
                            Text(stringResource(if (open) R.string.archive_topics_hide else R.string.archive_topics_example))
                        }
                        if (open) {
                            Text(topic.example.quote)
                            Text(stringResource(R.string.home_contact_context_time, topic.displayName,
                                topic.example.startMs / 1000), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (running) R.string.archive_cancel else R.string.archive_topics_back))
            }
        }
    )
}
