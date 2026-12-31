// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.tasks.*
import java.io.ByteArrayInputStream
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = ArchiveTestApplication::class, sdk = [30], qualifiers = "ru")
class TaskSourceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ArchiveActivity>()
    @get:Rule val folder = TemporaryFolder()
    private val source = TranscriptSegment(5000, 5300, "Осталось уточнить дату")
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private fun label(id: Int) = compose.activity.getString(id)

    @Test fun recordingOpensItsSavedTranscriptWithoutPlaybackOrRecognition() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val active = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val record = (active.import(AudioSource("call.wav") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added).recording
        active.saveTranscript(record.id, LocalTranscript(model, listOf(source)))
        compose.runOnIdle {
            with(compose.activity) {
                archive = active
                unlocked = true
                rows = listOf(record)
            }
        }
        compose.onNodeWithText(label(R.string.archive_transcript)).performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.onNodeWithText(source.text, substring = true).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertNull(compose.activity.player) }
        compose.onNodeWithText(label(R.string.archive_retranscribe)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.archive_transcript_tools)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.archive_text_export)).assertExists()
        compose.onNodeWithText(label(R.string.archive_read)).performScrollTo().performClick()
        compose.onNodeWithText(source.text).assertIsDisplayed()
    }

    private fun prepare(legacy: Boolean = false, changed: Boolean = false) {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val active = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val record = (active.import(AudioSource("call.wav") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added).recording
        val rows = List(25) { TranscriptSegment(it * 100L, it * 100L + 90, "Реплика $it") }
        active.saveTranscript(record.id, LocalTranscript(model, rows + source))
        val proposal = TaskProposal(UUID.randomUUID(), if (legacy) CallTaskKind.TASK else CallTaskKind.OPEN_QUESTION,
            "Срок", evidence = TaskEvidence(record.id, source.startMs, source.endMs),
            sourceFingerprint = if (legacy) null else TaskSourceFingerprint.of(source))
        repeat(12) {
            active.createTask(TaskDraft("Дата оплаты $it"), CallTaskKind.TASK, it.toLong())
        }
        val ledger = active.confirmTask(proposal, Task(proposal.id.toString(), "Срок оплаты"), 1)
        if (changed) active.saveTranscript(record.id, LocalTranscript(model, rows + source.copy(text = "Другой текст")))
        compose.runOnIdle {
            with(compose.activity) {
                archive = active
                unlocked = true
                this.rows = listOf(record)
                taskLedger = ledger
                taskMode = true
            }
        }
        compose.onNodeWithText(label(R.string.archive_task_search)).performScrollTo().performTextReplacement("оплаты")
        compose.onNode(hasScrollToIndexAction()).performScrollTo().performScrollToIndex(12)
    }

    private fun openSource() {
        compose.onNodeWithText(label(R.string.archive_task_open_source)).performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.waitForIdle()
    }

    @Test fun jumpsToExactQuoteWithoutPlayingAndBackRestoresTaskSearchAndScroll() {
        prepare()
        openSource()
        compose.onNodeWithText(label(R.string.archive_task_source_marker)).assertIsDisplayed()
        compose.onNodeWithText(source.text, substring = true).assertIsDisplayed()
        compose.runOnIdle {
            assertNull(compose.activity.player)
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.onNodeWithText("оплаты").assertExists()
        compose.onNodeWithText(label(R.string.archive_task_open_source)).assertIsDisplayed()
        openSource()
        compose.onNodeWithText(label(R.string.archive_task_back)).assertIsDisplayed().performClick()
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.onNodeWithText("оплаты").assertExists()
        compose.runOnIdle { assertNull(compose.activity.selectedTranscript) }
    }

    @Test fun staleQuoteBlocksNavigationAndDirectPlayback() {
        prepare(changed = true)
        openSource()
        compose.onNodeWithText(label(R.string.archive_evidence_changed)).assertIsDisplayed()
        compose.onNode(hasText(label(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText(label(R.string.archive_play), substring = true).performScrollTo().performClick()
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.onNodeWithText(label(R.string.archive_evidence_changed)).assertIsDisplayed()
        compose.runOnIdle {
            assertNull(compose.activity.selectedTranscript)
            assertNull(compose.activity.player)
        }
    }

    @Test fun editingDropsMarkerAndLockClearsReturnAndTranscript() {
        prepare()
        openSource()
        compose.onNodeWithText(label(R.string.archive_task_source_marker)).assertIsDisplayed()
        compose.runOnIdle {
            val activity = compose.activity
            val record = activity.selectedTranscript!!.first
            activity.correctTranscript(record, 25, source, "Дата согласована")
        }
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.onNodeWithText(label(R.string.archive_task_source_marker)).assertDoesNotExist()
        compose.onNodeWithText("Дата согласована", substring = true).assertExists()
        compose.runOnIdle { compose.activity.lock() }
        compose.onNodeWithText(label(R.string.archive_task_back)).assertDoesNotExist()
        compose.runOnIdle {
            assertNull(compose.activity.selectedTranscript)
            assertFalse(compose.activity.taskReturn)
            assertNull(compose.activity.transcriptAnchor)
            assertTrue(compose.activity.taskLedger.tasks.isEmpty())
        }
    }

    @Test fun noJumpForLegacyTaskWithoutFingerprint() {
        prepare(legacy = true)
        compose.onNodeWithText(label(R.string.archive_task_open_source)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.archive_evidence_check)).performScrollTo().performClick()
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.onNodeWithText(label(R.string.archive_evidence_legacy)).assertIsDisplayed()
    }
}

// Simulate the app-specific signature permission granted at install time on API 30.
class ArchiveTestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        org.robolectric.Shadows.shadowOf(this).grantPermissions("$packageName.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }
}
