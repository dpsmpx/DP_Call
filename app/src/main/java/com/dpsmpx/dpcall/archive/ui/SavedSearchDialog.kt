// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

private suspend fun ArchiveActivity.accessSavedSearches(
    add: ArchiveSearchInput?, remove: SavedSearch?
): List<SavedSearch> {
    val active = archive ?: throw SecurityException("Archive locked")
    val stamp = generation
    fun current() = generation == stamp && resumed && unlocked && archive === active &&
        active.isAuthorized() && callsPermitArchive() && searchMode
    check(!busy && current())
    val job = currentCoroutineContext().job
    operation = job
    busy = true
    archiveNavigationRunning = true
    try {
        val result = withContext(Dispatchers.IO) {
            ArchiveActivity.WRITER.withLock {
                fun cancelled() = !job.isActive || !callsPermitArchive()
                when {
                    add != null -> active.saveSearch(add, ::cancelled)
                    remove != null -> active.deleteSearch(remove, ::cancelled)
                    else -> active.savedSearches(::cancelled)
                }
            }
        }
        job.ensureActive()
        check(current())
        return result
    } finally {
        if (stamp == generation && operation === job) {
            busy = false
            archiveNavigationRunning = false
            operation = null
        }
    }
}

@Composable
internal fun ArchiveActivity.SavedSearchButton() {
    var open by remember(generation) { mutableStateOf(false) }
    TextButton(enabled = !busy, onClick = { open = true }) {
        Text(stringResource(R.string.saved_search_title))
    }
    if (!open) return
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { open = false }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<SavedSearch>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedSearch?>(null) }
    val scroll = remember { ScrollState(0) }
    suspend fun refresh(add: ArchiveSearchInput? = null, remove: SavedSearch? = null) {
        try {
            rows = accessSavedSearches(add, remove)
            if (add != null) scroll.scrollTo(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            rows = null
            failed = true
        }
    }
    LaunchedEffect(Unit) { refresh() }

    val pending = deleting
    if (pending != null) {
        DpDialog(
            bodyScrolls = true,
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.saved_search_remove)) },
            text = { Column(Modifier.verticalScroll(remember { ScrollState(0) })) { SearchDetails(pending.input) } },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    deleting = null
                    scope.launch { refresh(remove = pending) }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } }
        )
        return
    }
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.saved_search_title)) },
        text = {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.saved_search_notice), style = MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(R.string.saved_search_error), color = MaterialTheme.colorScheme.error)
                rows?.let { saved ->
                    val input = searchInput
                    when {
                        input.query.isBlank() -> Text(stringResource(R.string.saved_search_hint))
                        !SavedSearches.valid(input) -> Text(stringResource(R.string.saved_search_invalid))
                        saved.any { it.input == input } -> Text(stringResource(R.string.saved_search_exists))
                        saved.size >= SavedSearches.MAX_ENTRIES ->
                            Text(stringResource(R.string.saved_search_full, SavedSearches.MAX_ENTRIES))
                        else -> {
                            SearchDetails(input)
                            OutlinedButton(enabled = !busy, onClick = { scope.launch { refresh(add = input) } }) {
                                Text(stringResource(R.string.saved_search_add))
                            }
                        }
                    }
                    if (saved.isEmpty()) Text(stringResource(R.string.saved_search_empty))
                    for (row in saved) {
                        HorizontalDivider()
                        SearchDetails(row.input)
                        ActionFlow {
                            TextButton(enabled = !busy, onClick = {
                                if (resumed && unlocked && searchMode && archive?.isAuthorized() == true && callsPermitArchive()) {
                                    if (searchInput == row.input) invalidateSearchResults()
                                    else updateSearchInput(row.input)
                                    status = null
                                }
                                open = false
                            }) { Text(stringResource(R.string.saved_search_apply)) }
                            TextButton(enabled = !busy, onClick = { deleting = row }) { Text(stringResource(R.string.delete)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
private fun SearchDetails(input: ArchiveSearchInput) {
    Text(input.query, style = MaterialTheme.typography.titleSmall)
    val speaker = when {
        input.speaker < 0 -> stringResource(R.string.archive_speaker_unknown)
        input.speaker == 0 -> stringResource(R.string.archive_speaker_all)
        else -> stringResource(R.string.archive_speaker_number, input.speaker)
    }
    val match = stringResource(when {
        input.phraseOnly -> R.string.archive_search_exact_phrase
        input.wordPrefixes -> R.string.archive_search_prefix
        input.fuzzyEdits == 1 -> R.string.archive_search_one_edit
        input.fuzzyEdits == 2 -> R.string.archive_search_two_edits
        else -> R.string.saved_search_all_words
    })
    Text("$match · $speaker · ${transcriptSortLabel(input.sort)}", style = MaterialTheme.typography.bodySmall)
    if (input.source != TranscriptSource.ALL) {
        Text(transcriptSourceLabel(input.source), style = MaterialTheme.typography.bodySmall)
    }
    if (input.dateRange.active) {
        Text(stringResource(R.string.archive_dates_filter, transcriptDateLabel(input.dateRange)),
            style = MaterialTheme.typography.bodySmall)
    }
    if (input.fileQuery.isNotBlank()) {
        val label = if (input.includeLabels) R.string.saved_search_metadata else R.string.saved_search_file
        Text(stringResource(label, input.fileQuery), style = MaterialTheme.typography.bodySmall)
    } else if (input.includeLabels) {
        Text(stringResource(R.string.archive_search_include_labels), style = MaterialTheme.typography.bodySmall)
    }
}
