// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun spokenText(text: String, word: TranscriptWord?): AnnotatedString {
    if (word == null) return AnnotatedString(text)
    val color = MaterialTheme.colorScheme
    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(background = color.primary, color = color.onPrimary), word.from, word.until)
    }
}

/** Collect references only while the user is reviewing. Avoid copying transcript text. */
private data class Flag(val segment: Int, val ordinal: Int)

@Composable
internal fun TranscriptWordReview(
    modifier: Modifier, transcript: LocalTranscript, enabled: Boolean,
    onPlay: (Long) -> Unit, onEdit: (Int) -> Unit, onListen: (Int, Int) -> Unit
) = key(remember(transcript) { Any() }) {
    // Do not hash the entire word map on each player update.
    val flags by produceState<List<Flag>?>(null) {
        value = withContext(Dispatchers.Default) {
            buildList {
                for (i in transcript.segments.indices) {
                    if (i % 64 == 0) ensureActive()
                    transcript.wordsAt(i).forEachIndexed { j, word ->
                        if (word.needsReview) add(Flag(i, j))
                    }
                }
            }
        }
    }
    val rows = flags
    when {
        rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        rows.isEmpty() -> Text(stringResource(R.string.archive_words_none))
        else -> LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(stringResource(R.string.archive_words_hint, rows.size, TranscriptWord.REVIEW_THRESHOLD / 10),
                    style = MaterialTheme.typography.bodySmall)
            }
            items(rows.size) { i ->
                val (index, ordinal) = rows[i]
                val row = transcript.segments[index]
                val words = transcript.wordsAt(index)
                val word = words[ordinal]
                val context = remember(index, ordinal) {
                    val start = words[maxOf(0, ordinal - 3)].from
                    val end = words[minOf(words.lastIndex, ordinal + 3)].until
                    buildAnnotatedString {
                        append(row.text, start, end)
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
                            word.from - start, word.until - start)
                    }
                }
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(context, style = MaterialTheme.typography.bodyLarge)
                        TextButton(enabled = enabled, onClick = { onPlay(word.startMs) }) {
                            Text(stringResource(R.string.archive_words_seek, row.text.substring(word.from, word.until),
                                phraseTime(word.startMs)))
                        }
                        if (WordExcerpt.forReview(word) != null) {
                            FilledTonalButton(enabled = enabled, onClick = { onListen(index, ordinal) }) {
                                Text(stringResource(R.string.archive_word_listen))
                            }
                        }
                        TextButton(enabled = enabled, onClick = { onEdit(index) }) {
                            Text(stringResource(R.string.archive_text_edit))
                        }
                    }
                }
            }
        }
    }
}
