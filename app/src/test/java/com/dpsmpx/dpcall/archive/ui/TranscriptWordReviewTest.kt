// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class TranscriptWordReviewTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val row = TranscriptSegment(100, 1200, "пять или семь")
    private val model = AsrModel("asr", "1", "fixture", "test", "a".repeat(64), 1)
    private val words = listOf(TranscriptWord(0,4,100,250,700), TranscriptWord(5,8,340,540,null),
        TranscriptWord(9,13,800,1200,400))
    private var transcript by mutableStateOf(LocalTranscript(model, listOf(row),
        originalWordTimings = mapOf(0 to words)))
    private var position by mutableStateOf<Long?>(null)
    private var tracking = false
    private var seek: Long? = null
    private var edit: Int? = null

    private fun open() {
        ui.setContent {
            MaterialTheme {
                Column {
                    TranscriptReader(Modifier.height(340.dp), transcript, true, position,
                        onEdit = { edit = it }, onTracking = { tracking = it }, onPlay = { seek = it })
                }
            }
        }
    }

    private fun spans() = ui.onNodeWithText(row.text, useUnmergedTree = true)
        .fetchSemanticsNode().config[SemanticsProperties.Text].single().spanStyles

    @Test fun playbackHighlightsOnlyTheWordAtTheCursorAndClearsInPauses() {
        open()
        assertTrue(spans().isEmpty())
        ui.runOnIdle { position = 815 }
        assertEquals(9, spans().single().start)
        assertEquals(13, spans().single().end)
        ui.runOnIdle { position = 250 }
        assertTrue(spans().isEmpty())
        ui.runOnIdle { position = 340 }
        assertEquals(5, spans().single().start)
        ui.runOnIdle { position = null }
        assertTrue(spans().isEmpty())
    }

    @Test fun flaggedWordGoesToItsOwnTimestampAndAllowsCorrection() {
        open()
        ui.onNodeWithText("Проверить слова").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("К слову", substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithText("К слову", substring = true).assertCountEquals(1)
        ui.onNodeWithText("К слову «семь» · 0:00.800").performClick()
        ui.onNodeWithText("Исправить текст реплики").performClick()
        ui.runOnIdle {
            assertEquals(800L, seek)
            assertEquals(0, edit)
            transcript = TranscriptCorrections.edit(transcript, 0, TaskSourceFingerprint.of(row), "пять или шесть")
        }
        ui.waitUntil(10000) {
            ui.onAllNodesWithText("нет пометок", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onAllNodesWithText("К слову", substring = true).assertCountEquals(0)
        ui.onNodeWithText("Все реплики").performClick()
        ui.onNodeWithText("пять или шесть").assertExists()
    }

    @Test fun onlyTimedReaderWithOpenPlayerRequestsFasterPositionUpdates() {
        open()
        ui.runOnIdle { assertFalse(tracking); position = 815 }
        ui.runOnIdle { assertTrue(tracking) }
        ui.onNodeWithText("Проверить слова").performClick()
        ui.runOnIdle { assertFalse(tracking) }
        ui.onNodeWithText("Все реплики").performClick()
        ui.runOnIdle { assertTrue(tracking); position = null }
        ui.runOnIdle { assertFalse(tracking) }
    }

    @Test fun olderTranscriptKeepsTheOriginalReader() {
        transcript = LocalTranscript(model, listOf(row))
        open()
        ui.onNodeWithText("Проверить слова").assertDoesNotExist()
        ui.onNodeWithText(row.text).performClick()
        ui.runOnIdle { assertEquals(100L, seek) }
    }
}
