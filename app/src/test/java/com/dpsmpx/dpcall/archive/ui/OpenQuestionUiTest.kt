// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.tasks.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class OpenQuestionUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun label(id: Int) = compose.activity.getString(id)

    // performScrollTo moves only the nearest scrollable. Reveal the list in
    // its parent first, just as a user would by swiping over the controls.
    private fun revealList(text: String) {
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(text)) and
            !hasAnyAncestor(hasScrollAction())).performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    @Test fun onlyExplicitPendingIssueOffersReviewAndClickDoesNotPlay() {
        val quote = NoteEvidence(0, 0, 100, "Осталось уточнить дату", "a".repeat(64))
        val note = ConversationNote(NoteKind.OPEN_QUESTION, quote)
        val ordinary = ConversationNote(NoteKind.QUESTION, quote.copy(index=1,quote="Когда?"))
        val report = ConversationNotes(UUID.randomUUID(), listOf(note,ordinary), 2, 2, 0, false)
        var reviewed: ConversationNote? = null
        compose.setContent {
            MaterialTheme {
                ConversationNotesDialog(report,false,false,emptyList(),false,onRefresh={},onSave={_,_->},
                    onAnalyze={},onReview={_,_->fail("Unexpected inference")},onClear={},onOpen={fail("Unexpected playback")},onReviewQuestion={reviewed=it},
                    onExport={_,_,_->fail("Unexpected export")},onCancel={},onDismiss={})
            }
        }
        val text = label(R.string.archive_question_to_tasks)
        compose.onAllNodesWithText(text).assertCountEquals(1)
        assertNull(reviewed)
        revealList(text)
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(note,reviewed) }
    }

    @Test fun editorWaitsForExplicitSaveWithNoInferredSchedule() {
        val proposal = TaskProposal(UUID.randomUUID(),CallTaskKind.OPEN_QUESTION,"Осталось уточнить дату",
            evidence=TaskEvidence(UUID.randomUUID(),0,100),sourceFingerprint="a".repeat(64))
        val request = PrivateEditorRequest(Task(proposal.id.toString(),proposal.title),proposal.kind,proposal=proposal)
        var saved: Pair<TaskDraft,CallTaskKind>? = null
        compose.setContent {
            MaterialTheme {
                PrivateTaskEditor(request,onDismiss={fail("Unexpected dismissal")},onSave={draft,kind->saved=draft to kind})
            }
        }
        compose.onNodeWithText(proposal.title).performTextReplacement("Когда оплатить счёт?")
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText(label(R.string.archive_task_save)).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(TaskDraft("Когда оплатить счёт?") to CallTaskKind.OPEN_QUESTION,saved)
        }
    }

    @Test fun smallViewportWithLargeTextCanFilterAndResolveQuestion() {
        val question = newPrivateTask(TaskDraft("Срок оплаты"),CallTaskKind.OPEN_QUESTION,1)
        val task = newPrivateTask(TaskDraft("Подготовить акт"),CallTaskKind.TASK,2)
        val ledger = PrivateTaskLedger(listOf(question,task))
        var completed: String? = null
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.3f)) {
                    Box(Modifier.size(320.dp,420.dp)) {
                        ArchiveBody(PaddingValues(0.dp),remember { ScrollState(0) }) { listModifier ->
                            Spacer(Modifier.height(480.dp))
                            ArchiveTaskPanel(listModifier,ledger,emptyList(),false,false,false,null,null,
                                onConfirmReminders={},onToggleReminders={},onNewTask={},onEdit={},
                                onToggleDone={id,_->completed=id},onRemoveTarget={},onRemove={},
                                onSource={_,_->},onCloseReview={},viewport=remember { TaskViewport() })
                        }
                    }
                }
            }
        }
        compose.onNodeWithText(label(R.string.archive_task_kind_all),substring=true)
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNode(hasText(label(R.string.archive_task_kind_question)) and hasClickAction())
            .performClick()
        compose.onNodeWithText(task.task.title).assertDoesNotExist()
        revealList(question.task.title)
        compose.onNodeWithText(question.task.title).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(label(R.string.archive_question_resolve)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(question.task.id,completed) }
    }
}
