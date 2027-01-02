// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.TranscriptCorrections
import com.dpsmpx.dpcall.archive.TranscriptSegment
import com.dpsmpx.dpcall.archive.platform.ArchiveFilterFailure
import com.dpsmpx.dpcall.archive.platform.PhraseWindow
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.SoundChannel
import kotlinx.coroutines.*

internal fun phraseTime(ms: Long): String =
    archiveFormatTime(ms.toInt()) + "." + (ms % 1000).toString().padStart(3, '0')

@Composable
internal fun TranscriptCorrectionDialog(
    segment: TranscriptSegment, original: String?, busy: Boolean,
    initialNoise: NoiseLevel, initialGain: Boolean,
    recognize: suspend (NoiseLevel, Boolean) -> String?, save: (String) -> Unit, dismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(segment.text) }
    var noise by remember { mutableStateOf(initialNoise) }
    var gain by remember { mutableStateOf(initialGain) }
    var candidate by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val enabled = !busy && job == null
    fun reset() {
        job?.cancel()
        job = null
        candidate = null
        message = 0
    }
    fun close() { reset(); dismiss() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) reset()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); reset() }
    }
    fun retry() {
        if (job != null || busy) return
        reset()
        val pending = scope.launch(start = CoroutineStart.LAZY) {
            val worker = coroutineContext.job
            try {
                val result = recognize(noise, gain)
                ensureActive()
                if (job !== worker) return@launch
                if (result.isNullOrBlank()) message = R.string.archive_phrase_empty
                else if (result == draft) message = R.string.archive_phrase_same
                else if (TranscriptCorrections.validText(result)) candidate = result
                else message = R.string.archive_asr_error
            } catch (e: CancellationException) {
                throw e
            } catch (_: ArchiveFilterFailure) {
                if (job === worker) message = R.string.archive_filter_asr_error
            } catch (_: Exception) {
                if (job === worker) message = R.string.archive_asr_error
            } catch (_: LinkageError) {
                if (job === worker) message = R.string.archive_asr_error
            } finally {
                if (job === worker) job = null
            }
        }
        job = pending
        pending.start()
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest = ::close, title = { Text(stringResource(R.string.archive_text_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.archive_text_edit_notice), style = MaterialTheme.typography.bodySmall)
                original?.let { Text(stringResource(R.string.archive_text_original, it), style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(draft, {
                    draft = it.take(TranscriptCorrections.MAX_TEXT_BYTES)
                    message = 0
                }, Modifier.fillMaxWidth(), enabled = enabled,
                    label = { Text(stringResource(R.string.archive_text_edit)) }, minLines = 3, maxLines = 8,
                    isError = !TranscriptCorrections.validText(draft))
                if (original != null) TextButton(enabled = enabled, onClick = { draft = original; message = 0 }) {
                    Text(stringResource(R.string.archive_text_restore))
                }
                HorizontalDivider()
                if (PhraseWindow.supported(segment)) {
                    Text(stringResource(R.string.archive_phrase_hint, phraseTime(segment.startMs),
                        phraseTime(segment.endMs)), style = MaterialTheme.typography.bodySmall)
                    ArchiveSoundPicker(SoundChannel(noise), playback = false, enabled = enabled) {
                        if (noise != it.noise) { reset(); noise = it.noise }
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(gain, enabled = enabled, role = Role.Checkbox,
                            onValueChange = { reset(); gain = it }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(gain, null, enabled = enabled)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.archive_asr_normalize))
                    }
                    if (job != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        TextButton(onClick = ::reset) { Text(stringResource(R.string.preview_stop)) }
                    } else {
                        OutlinedButton(enabled = enabled, onClick = ::retry) {
                            Text(stringResource(R.string.archive_phrase_retry))
                        }
                    }
                    if (message != 0) Text(stringResource(message))
                    candidate?.let { text ->
                        Text(stringResource(R.string.archive_phrase_candidate), style = MaterialTheme.typography.labelLarge)
                        Text(text)
                        TextButton(enabled = enabled, onClick = { draft = text; reset() }) {
                            Text(stringResource(R.string.archive_phrase_use))
                        }
                    }
                } else Text(stringResource(R.string.archive_phrase_range, PhraseWindow.MAX_SECONDS),
                    style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = {
            TextButton(enabled = enabled && draft != segment.text && TranscriptCorrections.validText(draft),
                onClick = { reset(); save(draft) }) { Text(stringResource(R.string.archive_text_save)) }
        }, dismissButton = {
            TextButton(onClick = ::close) { Text(stringResource(R.string.cancel)) }
        })
}
