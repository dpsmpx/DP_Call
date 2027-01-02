// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.TranscriptHighlights
import com.dpsmpx.dpcall.archive.TranscriptHit
import com.dpsmpx.dpcall.archive.TranscriptSnippet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Compose only visible rows. Discard old spans immediately when a list slot is reused.
 * Keep the timestamp outside the searchable text and preserve the original semantics. */
@Composable
internal fun TranscriptMatchText(text: String, highlights: TranscriptHighlights, prefix: String = "") {
    var spans by remember(text, highlights) { mutableStateOf(emptyList<IntRange>()) }
    LaunchedEffect(text, highlights) {
        spans = withContext(Dispatchers.Default) { highlights.ranges(text) { ensureActive() } }
    }
    StyledMatchText(text, spans, prefix = prefix)
}

internal class TranscriptPreview(val snippet: TranscriptSnippet, val originalSpans: List<IntRange>)

@Composable
internal fun rememberTranscriptPreview(hit: TranscriptHit, highlights: TranscriptHighlights): TranscriptPreview? {
    var preview by remember(hit, highlights) { mutableStateOf<TranscriptPreview?>(null) }
    LaunchedEffect(hit, highlights) {
        preview = withContext(Dispatchers.Default) {
            val spans = highlights.ranges(hit.text) { ensureActive() }
            TranscriptPreview(TranscriptSnippet.create(hit.text, spans), spans)
        }
    }
    return preview
}

@Composable
internal fun TranscriptResultText(hit: TranscriptHit, highlights: TranscriptHighlights, restored: TranscriptPreview?) {
    if (hit.text.length <= TranscriptSnippet.MAX_LENGTH) {
        TranscriptMatchText(hit.text, highlights)
        return
    }
    // Never lay out the long original in the list, even while the preview is loading.
    val ready = restored ?: rememberTranscriptPreview(hit, highlights)
    var expanded by remember(hit, highlights) { mutableStateOf(false) }
    if (ready == null) {
        Text("…")
        return
    }
    StyledMatchText(ready.snippet.text, ready.snippet.spans)
    TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.archive_search_show_full)) }
    if (expanded) {
        DpDialog(
            bodyScrolls = true,
            onDismissRequest = { expanded = false },
            title = { Text(stringResource(R.string.archive_search_full_segment)) },
            text = {
                StyledMatchText(hit.text, ready.originalSpans,
                    modifier = Modifier.verticalScroll(remember { ScrollState(0) }))
            },
            confirmButton = {
                TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

@Composable
private fun StyledMatchText(text: String, spans: List<IntRange>, modifier: Modifier = Modifier, prefix: String = "") {
    val colors = MaterialTheme.colorScheme
    val style = SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer,
        textDecoration = TextDecoration.Underline)
    Text(remember(text, prefix, spans, style) {
        buildAnnotatedString {
            append(prefix)
            append(text)
            for (span in spans) addStyle(style, prefix.length + span.first, prefix.length + span.last + 1)
        }
    }, modifier = modifier)
}
