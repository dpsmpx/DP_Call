// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.io.ByteArrayInputStream
import java.time.Instant
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = ArchiveTestApplication::class, sdk = [30], qualifiers = "ru")
class CommunicationTopicsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ArchiveActivity>()
    @get:Rule val folder = TemporaryFolder()
    private val quote = "Договор подписан"
    private fun label(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun click(id: Int) = compose.onNodeWithText(label(id)).performScrollTo().assertIsDisplayed().performClick()

    private fun openStats(withText: Boolean = true) {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val active = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val time = Instant.now().minusSeconds(10).toEpochMilli()
        val call = SystemCallEntry(1, time, 30, SystemCallKind.INCOMING, "9001")
        val calls = listOf(call, call.copy(providerId=2, number="8002"),
            call.copy(providerId=3, startedAtMs=time-10L*86_400_000))
        active.importSystemHistory(calls)
        val record = (active.import(AudioSource("call.wav") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added).recording
        active.linkSystemCallRecording(SystemCallHistory.key(call), record.id, 1)
        val model = AsrModel("mock", "1", "test", "test", "a".repeat(64), 1)
        if (withText) active.saveTranscript(record.id, LocalTranscript(model, listOf(
            TranscriptSegment(1000, 1300, quote), TranscriptSegment(1400, 1800, "Проверю договор"))))
        val counts = SystemHistoryDirectory.linkCounts(active.systemCallLinks())
        compose.runOnIdle {
            with(compose.activity) {
                archive = active
                unlocked = true
                rows = listOf(record)
                systemHistory = calls
                historyLinkCounts = counts
                unifiedHistory = true
                showSystemHistory = true
            }
        }
        compose.onNodeWithText(label(R.string.unified_history_search)).performScrollTo().performTextReplacement("9001")
        click(R.string.archive_stats_title)
        compose.onNodeWithText(label(R.string.archive_stats_total, 2)).assertExists()
        compose.onNodeWithText(quote).assertDoesNotExist()
        compose.runOnIdle { assertFalse(compose.activity.analysisRunning) }
    }

    private fun analyze() {
        click(R.string.archive_topics_action)
        // The worker clears busy before Compose replaces Cancel with Back.
        val back = compose.onNodeWithText(label(R.string.archive_topics_back))
        compose.waitUntil(10000) { !compose.activity.busy && back.isDisplayed() }
        back.assertIsDisplayed()
    }

    @Test fun filteredPeriodControlsCoverageAndExampleIsExplicit() {
        openStats()
        click(R.string.phone_contacts_all)
        val seven = label(R.string.archive_stats_period, 7)
        compose.onNodeWithText(seven).performClick()
        compose.onNodeWithText(label(R.string.archive_stats_total, 1)).assertExists()
        analyze()
        compose.onNodeWithText(label(R.string.archive_topics_coverage, 1, 1)).assertExists()
        compose.onNodeWithText("Договор").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(quote).assertDoesNotExist()
        click(R.string.archive_topics_example)
        compose.onNodeWithText(quote).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(label(R.string.home_contact_context_time, "call.wav", 1L)).assertExists()
        compose.runOnIdle { assertNull(compose.activity.player) }
        compose.onNodeWithText(label(R.string.archive_topics_back)).performClick()
        compose.onNodeWithText(seven).assertExists()
        compose.onNodeWithText(quote).assertDoesNotExist()
        compose.onNode(hasText(label(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText("9001") and hasSetTextAction()).assertExists()
    }

    @Test fun missingTranscriptShowsCoverageAndNoGuessedTopic() {
        openStats(withText=false)
        analyze()
        compose.onNodeWithText(label(R.string.archive_topics_coverage, 0, 2)).assertExists()
        compose.onNodeWithText(label(R.string.archive_topics_files, 1, 1, 1, 0)).assertExists()
        compose.onNodeWithText(label(R.string.archive_topics_empty)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(label(R.string.archive_topics_example)).assertDoesNotExist()
    }

    @Test fun cancelWhileWaitingForArchiveReleasesBusyStateAndAllowsRetry() {
        openStats()
        assertTrue(ArchiveActivity.WRITER.tryLock())
        try {
            click(R.string.archive_topics_action)
            compose.runOnIdle { assertTrue(compose.activity.analysisRunning) }
            compose.onNodeWithText(label(R.string.archive_cancel)).performClick()
            compose.waitUntil(10000) { !compose.activity.busy }
            compose.onNodeWithText(label(R.string.archive_stats_title)).assertIsDisplayed()
        } finally {
            ArchiveActivity.WRITER.unlock()
        }
        analyze()
        compose.onNodeWithText(label(R.string.archive_topics_coverage, 1, 2)).assertExists()
    }

    @Test fun lockRemovesReportAndQuote() {
        openStats()
        analyze()
        click(R.string.archive_topics_example)
        compose.onNodeWithText(quote).assertExists()
        compose.runOnIdle { compose.activity.lock() }
        compose.onNodeWithText(quote).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.archive_topics_title)).assertDoesNotExist()
        compose.runOnIdle { assertFalse(compose.activity.unlocked) }
    }
}
