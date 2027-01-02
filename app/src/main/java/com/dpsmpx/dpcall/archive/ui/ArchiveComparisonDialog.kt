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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.webrtc.NoiseLevel

@Composable
internal fun ArchiveComparisonDialog(comparison: ArchiveSoundComparison, onClose: () -> Unit) {
    val session = comparison.session
    var level by remember(comparison) { mutableStateOf(false) }
    val idle = session.active == null
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = onClose,
        title = {
            Text(stringResource(if (comparison.wordPreview) R.string.archive_word_listen else R.string.archive_compare_sound))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(if (comparison.wordPreview) R.string.archive_word_clip_help else R.string.archive_compare_help,
                    archiveFormatTime(comparison.startMs)),
                    style = MaterialTheme.typography.bodySmall)
                when {
                    comparison.loading -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.archive_compare_loading))
                    }
                    !session.ready -> Text(stringResource(R.string.archive_playback_error),
                        color = MaterialTheme.colorScheme.error)
                    else -> {
                        FilledTonalButton(modifier = Modifier.fillMaxWidth(), enabled = idle,
                            onClick = { comparison.play(NoiseLevel.OFF) }) {
                            Text(stringResource(R.string.preview_original))
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth().toggleable(level, enabled = idle, role = Role.Checkbox,
                            onValueChange = { level = it }).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = level, onCheckedChange = null, enabled = idle)
                            Text(stringResource(R.string.sound_level), Modifier.padding(start = 8.dp))
                        }
                        for ((noise, label) in listOf(
                            NoiseLevel.LIGHT to R.string.sound_noise_light,
                            NoiseLevel.STRONG to R.string.sound_noise_strong,
                            NoiseLevel.RNNOISE to R.string.rn_listen
                        )) {
                            if (noise == NoiseLevel.RNNOISE && !comparison.neural) {
                                Text(stringResource(R.string.archive_compare_model), style = MaterialTheme.typography.bodySmall)
                            } else {
                                OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = idle,
                                    onClick = { comparison.play(noise, level) }) {
                                    Text(stringResource(label))
                                }
                            }
                        }
                        if (session.filterFailed || session.failed) {
                            Text(stringResource(if (session.filterFailed) R.string.rn_filter_failed else R.string.preview_failed),
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (!idle) TextButton(onClick = session::stop) { Text(stringResource(R.string.preview_stop)) }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        icon = if (idle) null else ({
            Text(stringResource(if (session.processing) R.string.rn_processing else R.string.preview_playing),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
        })
    )
}
