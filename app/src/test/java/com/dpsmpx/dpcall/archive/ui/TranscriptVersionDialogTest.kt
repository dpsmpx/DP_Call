// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.archive.AsrModel
import com.dpsmpx.dpcall.archive.LocalTranscript
import com.dpsmpx.dpcall.archive.TranscriptSegment
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class TranscriptVersionDialogTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val model = AsrModel("asr", "1", "fixture", "test", "a".repeat(64), 1)
    private val current = LocalTranscript(model, listOf(TranscriptSegment(10, 290, "Правка")),
        originalTexts = mapOf(0 to "Было"))
    private val next = LocalTranscript(model, listOf(TranscriptSegment(40, 300, "Результат")))
    private var accepted = 0
    private var kept = 0

    private fun open(text: LocalTranscript = next, restore: Boolean = false, replaces: Boolean = false) {
        ui.setContent {
            MaterialTheme {
                TranscriptVersionDialog(current, text, restore, current == text, replaces, false,
                    accept = { accepted++ }, keep = { kept++ })
            }
        }
    }

    @Test fun tabsDoNotPublishAndReplacingOlderVersionNeedsSecondConfirmation() {
        open(replaces = true)
        ui.onNodeWithText("Результат").assertExists()
        ui.onNodeWithText("Текущая").performClick()
        ui.onNodeWithText("Правка").assertExists()
        ui.onNodeWithText("Исправлено вручную").assertExists()
        ui.onNodeWithText("Новая").performClick()
        ui.onNodeWithText("Выбрать новую").performClick()
        ui.onNodeWithText("Архив хранит две версии", substring = true).assertExists()
        ui.onNodeWithText("Отмена").performClick()
        ui.runOnIdle { assertEquals(0, accepted) }
        ui.onNodeWithText("Выбрать новую").performClick()
        ui.onAllNodesWithText("Выбрать новую").filterToOne(hasClickAction() and hasAnyAncestor(isDialog()) and
            hasAnyAncestor(hasAnyDescendant(hasText("Архив хранит две версии", substring = true)))).performClick()
        ui.runOnIdle { assertEquals(1, accepted) }
    }

    @Test fun emptyCandidateOnlyAllowsKeepingActiveText() {
        open(LocalTranscript(model, emptyList()))
        ui.onNodeWithText("Выбрать новую").assertDoesNotExist()
        ui.onNodeWithText("Оставить текущую").performClick()
        ui.runOnIdle { assertEquals(1, kept); assertEquals(0, accepted) }
    }

    @Test fun restoreSwapsDirectly() {
        open(restore = true)
        ui.onNodeWithText("Предыдущая").assertIsSelected()
        ui.onNodeWithText("Вернуть предыдущую").performClick()
        ui.runOnIdle { assertEquals(1, accepted) }
    }

    @Test fun timelineAlignsSplitMergedAndMissingRows() {
        val rows = listOf(TranscriptSegment(500, 1400, "A"), TranscriptSegment(1500, 1700, "B"),
            TranscriptSegment(1500, 1800, "C"), TranscriptSegment(4000, 4100, "D"))
        assertEquals(0, versionPosition(rows, 0))
        assertEquals(0, versionPosition(rows, 1350))
        assertEquals(1, versionPosition(rows, 1500))
        assertEquals(3, versionPosition(rows, 3850))
        assertEquals(3, versionPosition(rows, 12000))
        assertEquals(0, versionPosition(emptyList(), 500))
    }
}
