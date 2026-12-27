// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.dpsmpx.dpcall.archive.TranscriptHighlights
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
    val colors = MaterialTheme.colorScheme
    val style = SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer,
        textDecoration = TextDecoration.Underline)
    Text(remember(text, prefix, spans, style) {
        buildAnnotatedString {
            append(prefix)
            append(text)
            for (span in spans) addStyle(style, prefix.length + span.first, prefix.length + span.last + 1)
        }
    })
}
