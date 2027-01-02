// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Store only the index of the first passage of each paragraph. */
internal class TranscriptParagraphs(rows: List<TranscriptSegment>, check: () -> Unit = {}) {
    private val starts = IntArray(rows.size)
    private val end = rows.size
    var size = 0
        private set

    init {
        var chars = 0
        for ((i, row) in rows.withIndex()) {
            if (i % 256 == 0) check()
            if (i == 0 || row.speaker != rows[i - 1].speaker || row.startMs - rows[i - 1].endMs >= 2000 ||
                i - starts[size - 1] >= 8 || chars + 1 + row.text.length > 900) {
                starts[size++] = i
                chars = 0
            } else chars++
            chars += row.text.length
        }
    }

    operator fun get(i: Int): IntRange {
        require(i in 0 until size)
        return starts[i] until if (i + 1 < size) starts[i + 1] else end
    }

    fun containing(index: Int): Int {
        require(index in 0 until end)
        val result = starts.binarySearch(index, 0, size)
        return if (result >= 0) result else -result - 2
    }
}

/** Only visible paragraphs need a joined string and local UTF-16 offsets. */
internal class TranscriptParagraph(private val source: LocalTranscript, val range: IntRange) {
    private val offsets = IntArray(range.last - range.first + 1)
    val text = buildString {
        for (i in range) {
            if (isNotEmpty()) append(' ')
            offsets[i - range.first] = length
            append(source.segments[i].text)
        }
    }

    fun offset(index: Int) = offsets[index - range.first]

    fun seekAt(char: Int): Long? {
        if (char !in text.indices || text[char].isWhitespace()) return null
        val index = range.last { offset(it) <= char }
        val local = char - offset(index)
        val words = source.wordsAt(index)
        val at = words.binarySearch { word ->
            when {
                local < word.from -> 1
                local >= word.until -> -1
                else -> 0
            }
        }
        return words.getOrNull(at)?.startMs ?: source.segments[index].startMs
    }
}

internal class ReaderViewport {
    var list by mutableStateOf(LazyListState())
    var paragraphs by mutableStateOf<TranscriptParagraphs?>(null)
    var continuous by mutableStateOf(false)
    var preparing by mutableStateOf(false)

    fun toggle() {
        val index = list.firstVisibleItemIndex
        val blocks = paragraphs
        if (blocks == null) {
            preparing = true
            return
        }
        list = LazyListState(if (continuous) blocks[index].first else blocks.containing(index))
        continuous = !continuous
    }
}

@Composable
internal fun ContinuousTranscript(
    modifier: Modifier, transcript: LocalTranscript, viewport: ReaderViewport,
    enabled: Boolean, active: Int?, word: TranscriptWord?, onPlay: (Long) -> Unit
) {
    val blocks = checkNotNull(viewport.paragraphs)
    Text(stringResource(R.string.archive_continuous_hint), style = MaterialTheme.typography.bodySmall)
    LazyColumn(modifier, state = viewport.list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(blocks.size) { block ->
            val paragraph = remember(transcript, block) { TranscriptParagraph(transcript, blocks[block]) }
            val index = active?.takeIf { it in paragraph.range }
            Column(Modifier.fillMaxWidth()) {
                SpeakerLabels.number(transcript.segments[paragraph.range.first].speaker)?.let {
                    Text(stringResource(R.string.archive_speaker_number, it),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                ParagraphText(transcript, paragraph, index, if (index == null) null else word, enabled, onPlay)
            }
        }
    }
}

@Composable
internal fun PrepareParagraphs(transcript: LocalTranscript, viewport: ReaderViewport) {
    LinearProgressIndicator(Modifier.fillMaxWidth())
    LaunchedEffect(viewport) {
        viewport.paragraphs = withContext(Dispatchers.Default) {
            TranscriptParagraphs(transcript.segments) { ensureActive() }
        }
        viewport.preparing = false
        viewport.toggle()
    }
}

@Composable
private fun ParagraphText(
    transcript: LocalTranscript, paragraph: TranscriptParagraph, index: Int?, word: TranscriptWord?,
    enabled: Boolean, onPlay: (Long) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val highlighted = remember(paragraph, index, word, colors) {
        buildAnnotatedString {
            append(paragraph.text)
            if (index != null) {
                val start = paragraph.offset(index)
                addStyle(SpanStyle(background = colors.secondaryContainer, color = colors.onSecondaryContainer),
                    start, start + transcript.segments[index].text.length)
                if (word != null) addStyle(SpanStyle(background = colors.primary, color = colors.onPrimary),
                    start + word.from, start + word.until)
            }
        }
    }
    val seek by rememberUpdatedState(onPlay)
    var layout by remember(paragraph) { mutableStateOf<TextLayoutResult?>(null) }
    val label = stringResource(R.string.archive_jump_time)
    val actions = remember(paragraph, label) {
        paragraph.range.map { i ->
            val ms = transcript.segments[i].startMs
            val time = phraseTime(ms.coerceAtMost(Int.MAX_VALUE.toLong()))
            CustomAccessibilityAction(label.format(time)) {
                seek(ms)
                true
            }
        }
    }
    val input = if (!enabled) Modifier else Modifier
        .semantics {
            onClick(actions.first().label, actions.first().action)
            customActions = actions.drop(1)
        }
        .pointerInput(paragraph) {
            detectTapGestures { point ->
                val result = layout ?: return@detectTapGestures
                // The layout returns a caret. A tap on the right half of a glyph may hit the next caret.
                val caret = result.getOffsetForPosition(point)
                val char = (caret downTo caret - 1).firstOrNull {
                    it in paragraph.text.indices && result.getBoundingBox(it).contains(point)
                } ?: return@detectTapGestures
                paragraph.seekAt(char)?.let(seek)
            }
        }
    Text(highlighted, input, style = MaterialTheme.typography.bodyLarge, onTextLayout = { layout = it })
}
