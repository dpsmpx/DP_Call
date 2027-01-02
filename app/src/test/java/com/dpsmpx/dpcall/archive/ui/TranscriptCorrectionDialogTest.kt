// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.archive.TranscriptSegment
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class TranscriptCorrectionDialogTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val source = TranscriptSegment(1000, 3450, "Девять", "A")
    private var saved: String? = null
    private var dismissed = false

    private fun open(segment: TranscriptSegment = source, run: suspend (NoiseLevel, Boolean) -> String?) {
        ui.setContent {
            MaterialTheme {
                TranscriptCorrectionDialog(segment, "Десять", false, NoiseLevel.STRONG, true, run,
                    save = { saved = it }, dismiss = { dismissed = true })
            }
        }
    }

    private fun retry() = ui.onNodeWithText("Распознать реплику заново").performScrollTo().performClick()

    @Test fun userMustReviewThenExplicitlySaveAndCanRestoreOriginal() {
        open { noise, gain ->
            assertEquals(NoiseLevel.STRONG, noise)
            assertTrue(gain)
            "Девятнадцать"
        }
        retry()
        ui.onNodeWithText("Девятнадцать").assertExists()
        ui.onNodeWithText("Сохранить исправление").assertIsNotEnabled()
        ui.onNodeWithText("Подставить в поле").performScrollTo().performClick()
        ui.runOnIdle { assertNull(saved) }
        ui.onNodeWithText("Сохранить исправление").assertIsEnabled()
        ui.onNodeWithText("Восстановить исходный текст").performScrollTo().performClick()
        ui.onNodeWithText("Сохранить исправление").performClick()
        ui.runOnIdle { assertEquals("Десять", saved) }
    }

    @Test fun emptySameAndFailedRunsPreserveUnsavedDraft() {
        var attempt = 0
        open { _, _ ->
            when (++attempt) {
                1 -> null
                2 -> "Черновик"
                else -> error("no model")
            }
        }
        ui.onNode(hasSetTextAction()).performTextReplacement("Черновик")
        for (notice in listOf("Речь не распознана", "Результат совпадает", "Ошибка локального распознавания")) {
            retry()
            ui.onNodeWithText(notice, substring = true).assertExists()
            ui.onNodeWithText("Подставить в поле").assertDoesNotExist()
        }
        ui.onNodeWithText("Сохранить исправление").performClick()
        ui.runOnIdle { assertEquals("Черновик", saved) }
    }

    @Test fun cancellingWorkLeavesEditorAndPreviousTextIntact() {
        var stopped = false
        open { _, _ -> try { awaitCancellation() } finally { stopped = true } }
        retry()
        ui.onNodeWithText("Остановить").performScrollTo().performClick()
        ui.runOnIdle {
            assertTrue(stopped)
            assertFalse(dismissed)
            assertNull(saved)
        }
        ui.onNodeWithText("Сохранить исправление").assertIsNotEnabled()
        ui.onNodeWithText("Отмена").performClick()
        ui.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun unknownDurationKeepsManualCorrection() {
        open(source.copy(endMs = source.startMs)) { _, _ -> error("unexpected retry") }
        ui.onNodeWithText("Распознать реплику заново").assertDoesNotExist()
        ui.onNodeWithText("Восстановить исходный текст").performScrollTo().performClick()
        ui.onNodeWithText("Сохранить исправление").assertIsEnabled()
    }
}
