// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.io.ByteArrayInputStream
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = ArchiveTestApplication::class, sdk = [30], qualifiers = "ru")
class SavedSearchUiTest {
    @get:Rule val compose = createAndroidComposeRule<ArchiveActivity>()
    @get:Rule val folder = TemporaryFolder()
    private val form = ArchiveSearchInput("Срок оплаты", true, "счёт", -1)
    private fun label(id: Int) = compose.activity.getString(id)
    private fun inDialog(id: Int) = compose.onNode(hasText(label(id)) and hasAnyAncestor(isDialog()))
    private fun click(id: Int) = inDialog(id).performScrollTo().assertIsDisplayed().performClick()
    private fun idle() {
        compose.waitForIdle()
        compose.waitUntil(10000) { !compose.activity.busy }
        compose.waitForIdle()
    }

    private fun prepare(input: ArchiveSearchInput = form): AuthorizedArchive {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val active = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val record = (active.import(AudioSource("Счёт.wav") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added).recording
        val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
        active.saveTranscript(record.id, LocalTranscript(model, listOf(
            TranscriptSegment(100, 200, "Срок оплаты завтра"), TranscriptSegment(300, 400, "Срок второй оплаты"))))
        compose.runOnIdle {
            with(compose.activity) {
                archive = active
                unlocked = true
                rows = listOf(record)
                searchMode = true
                searchInput = input
            }
        }
        return active
    }

    private fun open() {
        compose.onNodeWithText(label(R.string.saved_search_title)).performScrollTo().performClick()
        idle()
    }

    @Test fun explicitSaveAndApplyRestoresAllFieldsAndWaitsForFind() {
        val active = prepare()
        open()
        inDialog(R.string.saved_search_empty).assertExists()
        assertTrue(active.savedSearches().isEmpty())
        click(R.string.saved_search_add)
        idle()
        inDialog(R.string.saved_search_exists).assertExists()
        assertEquals(form, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        compose.runOnIdle { compose.activity.updateSearchInput(ArchiveSearchInput("завтра")) }
        compose.onNodeWithText(label(R.string.archive_find)).performScrollTo().performClick()
        idle()
        compose.runOnIdle { assertTrue(compose.activity.searched) }
        open()
        click(R.string.saved_search_apply)
        compose.runOnIdle {
            assertEquals(form, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
            assertTrue(compose.activity.hits.isEmpty())
        }
        compose.onNodeWithText(label(R.string.archive_find)).performScrollTo().performClick()
        idle()
        compose.runOnIdle { assertEquals("Срок оплаты завтра", compose.activity.hits.single().text) }
    }

    @Test fun removalRequiresConfirmationAndLeavesDraft() {
        val active = prepare()
        active.saveSearch(form)
        open()
        click(R.string.delete)
        inDialog(R.string.cancel).performClick()
        assertEquals(1, active.savedSearches().size)
        click(R.string.delete)
        inDialog(R.string.saved_search_remove).assertExists()
        inDialog(R.string.delete).performClick()
        idle()
        inDialog(R.string.saved_search_empty).assertExists()
        assertTrue(active.savedSearches().isEmpty())
        compose.runOnIdle { assertEquals(form, compose.activity.searchInput) }
    }

    @Test fun lockDiscardsPrivateListAndPendingConfirmation() {
        val active = prepare(ArchiveSearchInput())
        active.saveSearch(form)
        open()
        click(R.string.delete)
        compose.onNodeWithText(form.query).assertExists()
        compose.runOnIdle { compose.activity.lock() }
        compose.onNodeWithText(form.query).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.saved_search_remove)).assertDoesNotExist()
        assertFalse(active.isAuthorized())
    }

    @Test fun lockWhileSaveWaitsForWriterCancelsTheOperation() {
        val active = prepare()
        open()
        assertTrue(ArchiveActivity.WRITER.tryLock())
        val pending = try {
            click(R.string.saved_search_add)
            compose.runOnIdle {
                assertTrue(compose.activity.busy)
                val job = requireNotNull(compose.activity.operation)
                compose.activity.lock()
                job
            }
        } finally { ArchiveActivity.WRITER.unlock() }
        compose.waitUntil(10000) { pending.isCompleted }
        assertTrue(pending.isCancelled)
        assertFalse(active.isAuthorized())
        assertFalse(Files.exists(folder.root.toPath().resolve("saved-searches.enc")))
        compose.onNodeWithText(form.query).assertDoesNotExist()
    }

    @Test fun corruptedListBlocksWritesButLeavesOrdinarySearchAvailable() {
        val active = prepare()
        val path = folder.root.toPath().resolve("saved-searches.enc")
        Files.write(path, byteArrayOf(1, 2, 3))
        open()
        inDialog(R.string.saved_search_error).assertExists()
        inDialog(R.string.saved_search_add).assertDoesNotExist()
        inDialog(R.string.close).performClick()
        compose.onNodeWithText(label(R.string.archive_find)).performScrollTo().performClick()
        idle()
        compose.runOnIdle { assertEquals(1, compose.activity.hits.size) }
        assertTrue(active.isAuthorized())
        assertArrayEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(path))
    }
}
