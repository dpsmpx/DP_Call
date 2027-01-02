// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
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
        compose.onNodeWithText(label(R.string.ui_filters), substring = true).performScrollTo().performClick()
        return active
    }

    @Test fun collapsingFiltersKeepsActiveCriteriaAndFindOnTheFirstScreen() {
        prepare()
        val disclosure = compose.onNodeWithText(label(R.string.ui_filters) + " · 3")
        disclosure.performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.archive_search_include_labels)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.archive_find)).performScrollTo().assertIsDisplayed().performClick()
        idle()
        compose.runOnIdle {
            assertEquals(form, compose.activity.searchInput)
            assertEquals("Срок оплаты завтра", compose.activity.hits.single().text)
        }
        disclosure.performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.archive_search_exact_phrase)).assertIsSelected()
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

    private fun tap(id: Int) {
        compose.onNodeWithText(label(id)).performScrollTo().assertIsDisplayed().performClick()
        idle()
    }

    private fun assertHighlights(text: String, vararg expected: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollTo()
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        node.performScrollTo().assertIsDisplayed()
        fun value() = node.fetchSemanticsNode().config[SemanticsProperties.Text].single()
        if (expected.isNotEmpty()) compose.waitUntil(10000) { value().spanStyles.isNotEmpty() }
        val annotated = value()
        assertEquals(text, annotated.text)
        assertEquals(expected.toList(), annotated.spanStyles.map {
            assertEquals(TextDecoration.Underline, it.item.textDecoration)
            assertNotEquals(it.item.color, it.item.background)
            text.substring(it.start, it.end)
        })
    }

    private val longLine = "ввод ".repeat(45) + "Срок оплаты завтра" + " конец".repeat(45)
    private val preview = TranscriptSnippet.create(longLine, TranscriptHighlights(form).ranges(longLine)).text

    private fun searchLongLine(): AuthorizedArchive {
        val active = prepare()
        val id = active.list().single().id
        active.saveTranscript(id, requireNotNull(active.transcript(id)).copy(
            segments = listOf(TranscriptSegment(100, 200, longLine))))
        tap(R.string.archive_find)
        compose.onNode(hasScrollToIndexAction()).performScrollTo()
        compose.waitUntil(10000) { compose.onAllNodesWithText(preview).fetchSemanticsNodes().isNotEmpty() }
        return active
    }

    @Test fun longResultOpensFullHighlightedTextWithoutReplacingTheHit() {
        searchLongLine()
        assertHighlights(preview, "Срок", "оплаты")
        compose.onNodeWithText(longLine).assertDoesNotExist()
        tap(R.string.archive_search_show_full)
        inDialog(R.string.archive_search_full_segment).assertIsDisplayed()
        val full = compose.onNode(hasText(longLine) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(longLine, full.text)
        assertEquals(listOf("Срок", "оплаты"), full.spanStyles.map { full.text.substring(it.start, it.end) })
        inDialog(R.string.close).performClick()
        compose.onNodeWithText(longLine).assertDoesNotExist()
        assertHighlights(preview, "Срок", "оплаты")
        compose.runOnIdle { assertEquals(longLine, compose.activity.hits.single().text) }
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        assertHighlights("0:00 · $longLine", "Срок", "оплаты")
        tap(R.string.home_search_back)
        compose.waitUntil(10000) { compose.onAllNodesWithText(preview).fetchSemanticsNodes().isNotEmpty() }
        assertHighlights(preview, "Срок", "оплаты")
    }

    @Test fun restoringAnOffsetTallerThanTheLoadingRowKeepsTheLongResultVisible() {
        val active = prepare()
        val id = active.list().single().id
        val line = "начало\n".repeat(35) + "Срок оплаты завтра" + " конец".repeat(45)
        val rows = List(25) { i ->
            TranscriptSegment(i * 1000L, i * 1000L + 500, if (i == 9) line else "Срок оплаты $i")
        }
        active.saveTranscript(id, requireNotNull(active.transcript(id)).copy(segments = rows))
        val offset = (200 * compose.activity.resources.displayMetrics.density).toInt()
        compose.runOnIdle { compose.activity.searchTranscripts(form, ArchiveSearchPosition(9, offset)) }
        idle()
        val excerpt = TranscriptSnippet.create(line, TranscriptHighlights(form).ranges(line)).text
        compose.waitUntil(10000) { compose.onAllNodesWithText(excerpt).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollToIndexAction()).performScrollTo()
        compose.onNodeWithText(excerpt).assertIsDisplayed()
    }

    @Test fun lockingArchiveDisposesBothPreviewAndFullDialog() {
        searchLongLine()
        tap(R.string.archive_search_show_full)
        compose.onNodeWithText(longLine).assertExists()
        compose.runOnIdle { compose.activity.lock() }
        compose.onNodeWithText(longLine).assertDoesNotExist()
        compose.onNodeWithText(preview).assertDoesNotExist()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
    }

    @Test fun editsOutsidePreviewInvalidateSourceNavigation() {
        val active = searchLongLine()
        val id = active.list().single().id
        val changed = longLine.replaceFirst("ввод", "тест")
        assertEquals(preview, TranscriptSnippet.create(changed, TranscriptHighlights(form).ranges(changed)).text)
        active.saveTranscript(id, requireNotNull(active.transcript(id)).copy(
            segments = listOf(TranscriptSegment(100, 200, changed))))
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        compose.runOnIdle {
            assertNull(compose.activity.selectedTranscript)
            assertEquals(R.string.home_search_source_changed, compose.activity.status)
            assertTrue(compose.activity.hits.isEmpty())
        }
        compose.onNodeWithText(preview).assertDoesNotExist()
    }

    @Test fun highlightChangesWithQueryAndDisappearsOnLock() {
        prepare()
        tap(R.string.archive_find)
        val line = "Срок оплаты завтра"
        assertHighlights(line, "Срок", "оплаты")
        compose.onNodeWithText(label(R.string.archive_search_show_full)).assertDoesNotExist()
        compose.runOnIdle { compose.activity.updateSearchInput(ArchiveSearchInput("зевтро", fuzzyEdits = 2)) }
        compose.onNodeWithText(line).assertDoesNotExist()
        tap(R.string.archive_find)
        assertHighlights(line, "завтра")
        compose.runOnIdle {
            assertEquals(line, compose.activity.hits.single().text)
            compose.activity.lock()
        }
        compose.onNodeWithText(line).assertDoesNotExist()
        compose.runOnIdle { assertEquals(ArchiveSearchInput(), compose.activity.searchInput) }
    }

    @Test fun prefixHighlightsFollowOnlyTheVerifiedSourceAndLeaveItsTimestampAlone() {
        prepare(ArchiveSearchInput("сро зав", wordPrefixes = true))
        tap(R.string.archive_find)
        assertHighlights("Срок оплаты завтра", "Сро", "зав")
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        assertHighlights("0:00 · Срок оплаты завтра", "Сро", "зав")
        assertHighlights("0:00 · Срок второй оплаты")
        tap(R.string.home_search_back)
        assertHighlights("Срок оплаты завтра", "Сро", "зав")
    }

    @Test fun editingTheSourceClearsMarksAndReturningRefreshesResults() {
        prepare(ArchiveSearchInput("завтра"))
        tap(R.string.archive_find)
        assertHighlights("Срок оплаты завтра", "завтра")
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        assertHighlights("0:00 · Срок оплаты завтра", "завтра")
        compose.runOnIdle {
            val screen = compose.activity
            val (record, transcript) = requireNotNull(screen.selectedTranscript)
            screen.correctTranscript(record, 0, requireNotNull(transcript).segments.first(), "Оплатить сегодня")
        }
        idle()
        assertHighlights("0:00 · Оплатить сегодня")
        tap(R.string.home_search_back)
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
    }

    @Test fun labelFilterIsOptInAndResultMetadataIsClearedWithTheSearch() {
        val request = form.copy(fileQuery = "север")
        val active = prepare(request)
        val record = active.list().single()
        val draft = RecordingLabelDraft("Северный договор", listOf("Работа", "Срочно"))
        active.updateRecordingLabel(record, null, draft)
        tap(R.string.archive_find)
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
        tap(R.string.archive_search_include_labels)
        compose.onNodeWithText(label(R.string.archive_search_include_labels)).assertIsSelected()
        compose.runOnIdle {
            assertFalse(compose.activity.searched)
            assertEquals(request.copy(includeLabels = true), compose.activity.searchInput)
        }
        tap(R.string.archive_find)
        assertHighlights("Срок оплаты завтра", "Срок", "оплаты")
        for (value in listOf(draft.title, record.displayName, "Работа · Срочно")) {
            compose.onNodeWithText(value).performScrollTo().assertIsDisplayed()
        }
        tap(R.string.archive_search_include_labels)
        compose.runOnIdle { assertNull(compose.activity.searchReport) }
        compose.onNodeWithText(draft.title).assertDoesNotExist()
        tap(R.string.archive_search_include_labels)
        tap(R.string.archive_find)
        compose.runOnIdle {
            assertEquals(draft, compose.activity.searchReport?.labels?.get(record.id)?.draft)
            compose.activity.lock()
        }
        compose.onNodeWithText(draft.title).assertDoesNotExist()
        compose.onNodeWithText("Работа · Срочно").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(compose.activity.searchReport)
            assertEquals(ArchiveSearchInput(), compose.activity.searchInput)
        }
    }

    @Test fun applyingSavedTagSearchIsExplicitAndReturningFromSourceReloadsCurrentTags() {
        val request = form.copy(fileQuery = "работа")
        val active = prepare(request)
        val record = active.list().single()
        val original = active.updateRecordingLabel(record, null, RecordingLabelDraft("", listOf("Работа")))
        tap(R.string.archive_search_include_labels)
        open()
        val summary = compose.activity.getString(R.string.saved_search_metadata, request.fileQuery)
        compose.onNode(hasText(summary) and hasAnyAncestor(isDialog())).assertExists()
        click(R.string.saved_search_add)
        idle()
        val saved = request.copy(includeLabels = true)
        assertEquals(saved, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        tap(R.string.archive_search_include_labels)
        open()
        click(R.string.saved_search_apply)
        idle()
        compose.runOnIdle {
            assertEquals(saved, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
        }
        tap(R.string.archive_find)
        assertHighlights("Срок оплаты завтра", "Срок", "оплаты")
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        compose.runOnIdle { assertNull(compose.activity.searchReport) }
        active.updateRecordingLabel(record, original, RecordingLabelDraft("Личное", emptyList()))
        tap(R.string.home_search_back)
        compose.runOnIdle {
            assertEquals(saved, compose.activity.searchInput)
            assertTrue(compose.activity.searched)
            assertTrue(compose.activity.hits.isEmpty())
            assertTrue(requireNotNull(compose.activity.searchReport).labels.isEmpty())
        }
    }

    @Test fun unreadableLabelsGiveAnExplicitErrorAndFilenameOnlySearchStillWorks() {
        val active = prepare(form.copy(includeLabels = true))
        val record = active.list().single()
        active.updateRecordingLabel(record, null, RecordingLabelDraft("Оплата", emptyList()))
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(1, compose.activity.hits.size) }
        Files.write(folder.root.toPath().resolve("recording-labels.enc"), byteArrayOf(1))
        tap(R.string.archive_find)
        compose.onNodeWithText(label(R.string.archive_search_labels_error)).assertExists()
        compose.runOnIdle { assertNull(compose.activity.searchReport) }
        tap(R.string.archive_search_include_labels)
        compose.onNodeWithText(label(R.string.archive_search_labels_error)).assertDoesNotExist()
        tap(R.string.archive_find)
        compose.runOnIdle {
            assertEquals(record.id, compose.activity.hits.single().recordingId)
            assertTrue(requireNotNull(compose.activity.searchReport).labels.isEmpty())
        }
    }

    private fun openDates() {
        compose.onNodeWithText(compose.activity.getString(R.string.archive_dates_filter, ""),
            substring = true).performScrollTo().performClick()
        inDialog(R.string.archive_dates_title).assertExists()
    }

    private fun enterDate(index: Int, date: String) {
        compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))[index]
            .performScrollTo().performTextReplacement(date)
    }

    @Test fun invalidDatesCannotApplyAndCancellingLeavesResultsIntact() {
        prepare()
        tap(R.string.archive_find)
        openDates()
        enterDate(0, "2023-02-29")
        inDialog(R.string.archive_dates_invalid).assertExists()
        inDialog(R.string.saved_search_apply).assertIsNotEnabled()
        enterDate(0, "2024-02-29")
        enterDate(1, "2024-02-28")
        inDialog(R.string.archive_dates_reversed).assertExists()
        inDialog(R.string.saved_search_apply).assertIsNotEnabled()
        enterDate(1, "2024-02-29")
        inDialog(R.string.saved_search_apply).assertIsEnabled()
        inDialog(R.string.cancel).performClick()
        compose.runOnIdle {
            assertEquals(form, compose.activity.searchInput)
            assertEquals("Срок оплаты завтра", compose.activity.hits.single().text)
        }
    }

    @Test fun oneDayUsesFileDateWithRelevanceAndSurvivesNavigationThenClears() {
        val active = prepare()
        val imported = active.list().single()
        val day = LocalDate.of(2001, 2, 3)
        val time = day.atTime(23, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val record = (active.import(AudioSource("Счёт ранее.wav", modifiedAtMs = time) {
            ByteArrayInputStream(byteArrayOf(2))
        }) as ImportResult.Added).recording
        active.saveTranscript(record.id, requireNotNull(active.transcript(imported.id)).copy(
            segments = listOf(TranscriptSegment(1, 2, "Срок оплаты вчера"))))
        val records = active.list()
        compose.runOnIdle { compose.activity.rows = records }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(2, compose.activity.hits.size) }
        openDates()
        enterDate(0, day.toString())
        enterDate(1, day.toString())
        inDialog(R.string.saved_search_apply).performClick()
        compose.runOnIdle {
            assertFalse(compose.activity.searched)
            assertTrue(compose.activity.hits.isEmpty())
            assertEquals(form.copy(dateRange = TranscriptDateRange(day, day)), compose.activity.searchInput)
        }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(record.id, compose.activity.hits.single().recordingId) }
        compose.onNode(hasScrollToIndexAction()).performScrollTo()
        val dateLabel = compose.activity.getString(R.string.archive_search_modified,
            DateFormat.getDateTimeInstance().format(Date(time)))
        compose.onNodeWithText(dateLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        tap(R.string.home_search_back)
        compose.runOnIdle { assertEquals(record.id, compose.activity.hits.single().recordingId) }
        openDates()
        click(R.string.archive_dates_clear)
        inDialog(R.string.saved_search_apply).performClick()
        tap(R.string.archive_find)
        compose.runOnIdle {
            assertEquals(form, compose.activity.searchInput)
            assertEquals(2, compose.activity.hits.size)
        }
    }

    @Test fun openEndedRangeIsOnlySavedExplicitlyAndRestoresWithoutRunning() {
        val active = prepare()
        openDates()
        val day = LocalDate.of(2024, 2, 29)
        enterDate(1, day.toString())
        inDialog(R.string.saved_search_apply).performClick()
        idle()
        val request = form.copy(dateRange = TranscriptDateRange(through = day))
        compose.runOnIdle { assertEquals(request, compose.activity.searchInput) }
        assertTrue(active.savedSearches().isEmpty())
        open()
        click(R.string.saved_search_add)
        idle()
        assertEquals(request, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        compose.runOnIdle { compose.activity.updateSearchInput(form) }
        open()
        compose.onNode(hasText(day.toString(), substring = true) and hasAnyAncestor(isDialog())).assertExists()
        click(R.string.saved_search_apply)
        compose.runOnIdle {
            assertEquals(request, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
        }
    }

    @Test fun shortcutsSetCalendarDatesAndLockDiscardsDialogAndFilter() {
        prepare()
        val today = LocalDate.now()
        openDates()
        click(R.string.archive_dates_week)
        inDialog(R.string.saved_search_apply).performClick()
        compose.runOnIdle {
            assertEquals(TranscriptDateRange(today.minusDays(6), today), compose.activity.searchInput.dateRange)
        }
        openDates()
        click(R.string.archive_task_today)
        inDialog(R.string.saved_search_apply).performClick()
        compose.runOnIdle { assertEquals(TranscriptDateRange(today, today), compose.activity.searchInput.dateRange) }
        openDates()
        enterDate(0, "2001-02-03")
        compose.runOnIdle { compose.activity.lock() }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("2001-02-03", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(ArchiveSearchInput(), compose.activity.searchInput) }
    }

    private fun selectSource(option: Int) {
        compose.onNodeWithText(label(R.string.archive_search_source), substring = true)
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(label(option)).performClick()
        idle()
    }

    private fun linkToCall(active: AuthorizedArchive, record: ArchiveRecording): SystemCallKey {
        val call = SystemCallEntry(1, 100, 1, SystemCallKind.INCOMING, "9001")
        active.importSystemHistory(listOf(call))
        val key = SystemCallHistory.key(call)
        active.linkSystemCallRecording(key, record.id, 1000)
        return key
    }

    @Test fun changingSourceClearsOldResultsAndCombinesWithOtherFilters() {
        val active = prepare()
        val ordinary = active.list().single()
        val linked = (active.import(AudioSource("Счёт ранее.wav") {
            ByteArrayInputStream(byteArrayOf(2))
        }) as ImportResult.Added).recording
        active.saveTranscript(linked.id, requireNotNull(active.transcript(ordinary.id)))
        linkToCall(active, linked)
        val rows = active.list()
        compose.runOnIdle { compose.activity.rows = rows }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(2, compose.activity.hits.size) }
        selectSource(R.string.archive_search_source_system)
        compose.runOnIdle {
            assertNull(compose.activity.searchReport)
            assertEquals(form.copy(source = TranscriptSource.SYSTEM), compose.activity.searchInput)
        }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(linked.id, compose.activity.hits.single().recordingId) }
        selectSource(R.string.archive_search_source_unlinked)
        compose.onNodeWithText(label(R.string.archive_search_source_unlinked_hint)).assertExists()
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(ordinary.id, compose.activity.hits.single().recordingId) }
        selectSource(R.string.archive_search_source_p2p)
        tap(R.string.archive_find)
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
        selectSource(R.string.archive_search_source_all)
        tap(R.string.archive_find)
        compose.runOnIdle {
            assertEquals(form, compose.activity.searchInput)
            assertEquals(2, compose.activity.hits.size)
        }
    }

    @Test fun savedSourceRefreshesLinksOnReturnAndResetsOnLock() {
        val active = prepare()
        val record = active.list().single()
        val key = linkToCall(active, record)
        selectSource(R.string.archive_search_source_system)
        open()
        inDialog(R.string.archive_search_source_system).assertExists()
        click(R.string.saved_search_add)
        idle()
        val saved = form.copy(source = TranscriptSource.SYSTEM)
        assertEquals(saved, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        selectSource(R.string.archive_search_source_all)
        open()
        click(R.string.saved_search_apply)
        idle()
        compose.runOnIdle {
            assertEquals(saved, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
        }
        tap(R.string.archive_find)
        assertHighlights("Срок оплаты завтра", "Срок", "оплаты")
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        active.unlinkSystemCallRecording(key, record.id)
        tap(R.string.home_search_back)
        compose.runOnIdle {
            assertEquals(saved, compose.activity.searchInput)
            assertTrue(compose.activity.searched)
            assertTrue(compose.activity.hits.isEmpty())
            compose.activity.lock()
        }
        compose.runOnIdle {
            assertEquals(ArchiveSearchInput(), compose.activity.searchInput)
            assertNull(compose.activity.searchReport)
        }
    }

    @Test fun unreadableLinksDoNotShowUnlinkedHitsAndAllRecordingsStillWorks() {
        val active = prepare(form.copy(source = TranscriptSource.UNLINKED))
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(1, compose.activity.hits.size) }
        linkToCall(active, active.list().single())
        Files.write(folder.root.toPath().resolve("system-call-links.enc"), byteArrayOf(1))
        tap(R.string.archive_find)
        compose.onNodeWithText(label(R.string.archive_search_links_error)).assertExists()
        compose.runOnIdle { assertNull(compose.activity.searchReport) }
        selectSource(R.string.archive_search_source_all)
        compose.onNodeWithText(label(R.string.archive_search_links_error)).assertDoesNotExist()
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(1, compose.activity.hits.size) }
    }

    private fun selectOrder(labelId: Int) {
        compose.onNodeWithText(label(R.string.archive_search_sort), substring = true)
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(label(labelId)).performClick()
        idle()
    }

    @Test fun dateSortUsesFileAndImportLabelsAndClearsPreviousResults() {
        val active = prepare()
        val imported = active.list().single()
        val file = (active.import(AudioSource("Счёт ранее.wav", modifiedAtMs = 1000000L) {
            ByteArrayInputStream(byteArrayOf(2))
        }) as ImportResult.Added).recording
        active.saveTranscript(file.id, requireNotNull(active.transcript(imported.id)).copy(
            segments = listOf(TranscriptSegment(1, 2, "Срок оплаты вчера"))))
        val records = active.list()
        compose.runOnIdle { compose.activity.rows = records }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(2, compose.activity.hits.size) }
        selectOrder(R.string.archive_search_oldest)
        compose.runOnIdle {
            assertFalse(compose.activity.searched)
            assertTrue(compose.activity.hits.isEmpty())
            assertEquals(form.copy(sort = TranscriptSort.OLDEST), compose.activity.searchInput)
        }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(listOf(file.id, imported.id), compose.activity.hits.map { it.recordingId }) }
        fun checkDate(id: Int, date: Long) {
            val value = compose.activity.getString(id, DateFormat.getDateTimeInstance().format(Date(date)))
            compose.onNode(hasScrollToIndexAction()).performScrollTo()
            compose.onNodeWithText(value).performScrollTo().assertIsDisplayed()
        }
        checkDate(R.string.archive_search_modified, requireNotNull(file.sourceModifiedAtMs))
        selectOrder(R.string.archive_search_newest)
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(listOf(imported.id, file.id), compose.activity.hits.map { it.recordingId }) }
        checkDate(R.string.archive_search_imported, imported.importedAtMs)
        selectOrder(R.string.archive_search_relevance)
        compose.onNodeWithText(label(R.string.archive_search_date_hint)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(form, compose.activity.searchInput) }
    }

    @Test fun savedOrderSurvivesSourceNavigationAndClearsOnLock() {
        val active = prepare()
        selectOrder(R.string.archive_search_newest)
        val sorted = form.copy(sort = TranscriptSort.NEWEST)
        open()
        click(R.string.saved_search_add)
        idle()
        assertEquals(sorted, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        selectOrder(R.string.archive_search_relevance)
        open()
        compose.onNode(hasText(label(R.string.archive_search_newest), substring = true) and
            hasAnyAncestor(isDialog())).assertExists()
        click(R.string.saved_search_apply)
        idle()
        compose.runOnIdle {
            assertEquals(sorted, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
        }
        tap(R.string.archive_find)
        compose.onNode(hasScrollToIndexAction()).performScrollTo()
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().performClick()
        idle()
        tap(R.string.home_search_back)
        compose.runOnIdle {
            assertEquals(sorted, compose.activity.searchInput)
            assertEquals("Срок оплаты завтра", compose.activity.hits.single().text)
            compose.activity.lock()
        }
        compose.runOnIdle { assertEquals(ArchiveSearchInput(), compose.activity.searchInput) }
        compose.onNodeWithText(label(R.string.archive_search_newest), substring = true).assertDoesNotExist()
    }

    @Test fun prefixModeIsExplicitAndExclusiveWithExactPhrase() {
        prepare(ArchiveSearchInput("сро опла"))
        tap(R.string.archive_find)
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
        tap(R.string.archive_search_prefix)
        compose.onNodeWithText(label(R.string.archive_search_prefix)).assertIsSelected()
        compose.runOnIdle { assertFalse(compose.activity.searched) }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(2, compose.activity.hits.size) }
        tap(R.string.archive_search_exact_phrase)
        compose.onNodeWithText(label(R.string.archive_search_prefix)).assertIsNotSelected()
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
        tap(R.string.archive_find)
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
        tap(R.string.archive_search_prefix)
        compose.onNodeWithText(label(R.string.archive_search_exact_phrase)).assertIsNotSelected()
        tap(R.string.archive_search_prefix)
        compose.runOnIdle { assertEquals(ArchiveSearchInput("сро опла"), compose.activity.searchInput) }
    }

    @Test fun prefixFiltersSurviveSaveAndApplyWithoutAutomaticSearch() {
        val input = ArchiveSearchInput("сро опла", fileQuery = "счет", speaker = -1)
        val active = prepare(input)
        tap(R.string.archive_search_prefix)
        open()
        click(R.string.saved_search_add)
        idle()
        val saved = input.copy(wordPrefixes = true)
        assertEquals(saved, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        compose.runOnIdle { compose.activity.updateSearchInput(ArchiveSearchInput()) }
        open()
        compose.onNode(hasText(label(R.string.archive_search_prefix), substring = true) and
            hasAnyAncestor(isDialog())).assertExists()
        click(R.string.saved_search_apply)
        compose.runOnIdle {
            assertEquals(saved, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
        }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(2, compose.activity.hits.size) }
    }

    @Test fun returnFromSourceRepeatsPrefixSearchWithCurrentTranscript() {
        val input = ArchiveSearchInput("сро зав", fileQuery = "счет", speaker = -1, wordPrefixes = true)
        val active = prepare(input)
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(1, compose.activity.hits.size) }
        compose.onNode(hasScrollToIndexAction()).performScrollTo()
        compose.onNodeWithText(label(R.string.home_search_open_source), substring = true)
            .performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        idle()
        compose.runOnIdle {
            val screen = compose.activity
            assertTrue("Source navigation failed, status=${screen.status?.let(::label)}, hits=${screen.hits.size}",
                screen.searchReturn)
            assertEquals("Срок оплаты завтра", compose.activity.selectedTranscript?.second?.segments?.first()?.text)
        }
        val record = active.list().single()
        val old = requireNotNull(active.transcript(record.id))
        active.saveTranscript(record.id, old.copy(segments = old.segments.drop(1)))
        tap(R.string.home_search_back)
        compose.runOnIdle {
            assertEquals(input, compose.activity.searchInput)
            assertTrue(compose.activity.searched)
            assertTrue(compose.activity.hits.isEmpty())
        }
    }

    @Test fun fuzzyThresholdIsExplicitAndSwitchingModesClearsOldResults() {
        val input = ArchiveSearchInput("зевтро", wordPrefixes = true)
        prepare(input)
        tap(R.string.archive_search_one_edit)
        compose.runOnIdle { assertEquals(1, compose.activity.searchInput.fuzzyEdits) }
        tap(R.string.archive_find)
        compose.runOnIdle { assertTrue(compose.activity.hits.isEmpty()) }
        tap(R.string.archive_search_two_edits)
        compose.runOnIdle { assertFalse(compose.activity.searched) }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals("Срок оплаты завтра", compose.activity.hits.single().text) }
        tap(R.string.archive_search_exact_phrase)
        compose.runOnIdle {
            assertEquals(ArchiveSearchInput("зевтро", phraseOnly = true), compose.activity.searchInput)
            assertTrue(compose.activity.hits.isEmpty())
        }
        tap(R.string.archive_search_one_edit)
        tap(R.string.archive_search_prefix)
        compose.runOnIdle { assertEquals(input, compose.activity.searchInput) }
        tap(R.string.archive_search_two_edits)
        tap(R.string.archive_search_two_edits)
        compose.runOnIdle { assertEquals(ArchiveSearchInput("зевтро"), compose.activity.searchInput) }
    }

    @Test fun fuzzySearchRestoresSavedThresholdAndFiltersWithoutAutoRun() {
        val input = ArchiveSearchInput("оплаты завтро", fileQuery = "счет", speaker = -1)
        val active = prepare(input)
        tap(R.string.archive_search_one_edit)
        open()
        click(R.string.saved_search_add)
        idle()
        val saved = input.copy(fuzzyEdits = 1)
        assertEquals(saved, active.savedSearches().single().input)
        inDialog(R.string.close).performClick()
        compose.runOnIdle { compose.activity.updateSearchInput(ArchiveSearchInput()) }
        open()
        compose.onNode(hasText(label(R.string.archive_search_one_edit), substring = true) and
            hasAnyAncestor(isDialog())).assertExists()
        click(R.string.saved_search_apply)
        compose.runOnIdle {
            assertEquals(saved, compose.activity.searchInput)
            assertFalse(compose.activity.searched)
        }
        tap(R.string.archive_find)
        compose.runOnIdle { assertEquals(1, compose.activity.hits.size) }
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
