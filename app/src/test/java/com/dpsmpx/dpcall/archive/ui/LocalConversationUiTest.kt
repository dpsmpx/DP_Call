// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import com.dpsmpx.dpcall.archive.ConversationNote
import com.dpsmpx.dpcall.archive.NoteKind
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.LocalLanguageModel
import com.dpsmpx.dpcall.archive.NoteEvidence
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class LocalConversationUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun text(id: Int) = compose.activity.getString(id)

    @Test fun modelRequiresExplicitActionAndQueryEditClearsReply() {
        var reply by mutableStateOf<LocalReply?>(null)
        val quote = NoteEvidence(0, 1000, 2000, "Доставка стоит 500 рублей.", "a".repeat(64))
        var sent: String? = null
        var played: Long? = null
        compose.setContent {
            MaterialTheme {
                ConversationQuestionContent(null, false, false, reply, true, LocalLanguageModel.entries,
                    onLocal = { question, model ->
                        sent = question
                        reply = LocalReply(model, R.string.llm_selected, listOf(quote), 1)
                    }, onQuery = { fail() }, onClear = { reply = null }, onCancel = {},
                    onPlay = { played = it }, onDismiss = {}, onModels = { fail() })
            }
        }
        val ask = compose.activity.getString(R.string.llm_ask, LocalLanguageModel.Q8.title)
        val list = compose.onNode(hasScrollToIndexAction())
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("Доставка")
        compose.runOnIdle { assertNull(sent) }
        list.performScrollToNode(hasText(ask))
        compose.onNodeWithText(ask).performClick()
        compose.runOnIdle {
            assertEquals("Доставка", sent)
            assertEquals(LocalLanguageModel.Q8, reply?.model)
            assertNull(played)
        }
        list.performScrollToNode(hasText(quote.quote))
        compose.onNodeWithText(quote.quote).assertIsDisplayed()
        list.performScrollToIndex(0)
        field.performTextClearance()
        compose.runOnIdle { assertNull(reply) }
    }

    @Test fun unsupportedDeviceRetainsOrdinaryQuestionFlow() {
        var query: String? = null
        compose.setContent {
            MaterialTheme {
                ConversationQuestionContent(null, false, false, null, false, emptyList(),
                    onLocal = { _, _ -> fail() }, onQuery = { query = it }, onClear = {},
                    onCancel = {}, onPlay = {}, onDismiss = {}, onModels = { fail() })
            }
        }
        compose.onNodeWithText(text(R.string.llm_unsupported)).assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("Доставка")
        compose.onNodeWithText(text(R.string.archive_question_find)).performClick()
        compose.runOnIdle { assertEquals("Доставка", query) }
    }

    @Test fun agreementsRequireExplicitActionAndOpenOnlyTheSelectedOriginalNote() {
        val quote = NoteEvidence(3, 5000, 6200, "Я пришлю счёт.", "c".repeat(64))
        val note = ConversationNote(NoteKind.PROMISE, quote)
        var reply by mutableStateOf<LocalReply?>(null)
        var opened: ConversationNote? = null
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AgreementReview(listOf(note), listOf(LocalLanguageModel.Q4), false, reply,
                        onReview = {
                            reply = LocalReply(it, R.string.llm_selected, listOf(quote, quote.copy(quote = "Подмена")), 2)
                        }, onOpen = { opened = it }, onModels = { fail() })
                }
            }
        }
        compose.runOnIdle { assertNull(reply) }
        val ask = compose.activity.getString(R.string.llm_ask, LocalLanguageModel.Q4.title)
        compose.onNodeWithText(ask).performScrollTo().performClick()
        compose.onNodeWithText(quote.quote).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Подмена").assertDoesNotExist()
        compose.runOnIdle { assertNull(opened) }
        val play = compose.activity.getString(R.string.archive_notes_play_at, 5L)
        compose.onNodeWithText(play).performScrollTo().performClick()
        compose.runOnIdle { assertSame(note, opened) }
    }
}
