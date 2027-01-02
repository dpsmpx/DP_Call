// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui

import com.dpsmpx.dpcall.call.Restriction
import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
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
import com.dpsmpx.dpcall.archive.ui.*
import com.dpsmpx.dpcall.call.RelayStatus
import com.dpsmpx.dpcall.telephony.SimDialDialog
import com.dpsmpx.dpcall.ui.components.DpDialog
import com.dpsmpx.dpcall.ui.home.*
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(application = ArchiveTestApplication::class, sdk = [30], qualifiers = "ru-w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private fun title(id: Int) = ui.activity.getString(id)

    // Opt-in fixtures only. Never capture the window of a running installation.
    private fun capture(file: String, dialog: Boolean = false) {
        val dir = System.getenv("DPCALL_PHONE_SHOTS") ?: return
        val image = ui.runOnIdle {
            val root = if (dialog) ShadowDialog.getLatestDialog().window!!.decorView else ui.activity.window.decorView
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
        File(dir, "$file.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun introductionIncludesBothRoutesAndVisibleStart() {
        var started = false
        ui.setContent { DPCallTheme { OnboardingDialog(firstRun = true) { started = true } } }
        ui.onNodeWithText(title(R.string.onboarding_2_title)).assertIsDisplayed()
        ui.onNodeWithText(title(R.string.onboarding_3_title)).assertIsDisplayed()
        ui.onNodeWithText(title(R.string.start)).assertIsDisplayed()
        capture("welcome", true)
        ui.onNodeWithText(title(R.string.start)).performClick()
        ui.runOnIdle { assertTrue(started) }
    }

    @Test fun settingsFitsAndBackReturnsToCategories() {
        var closed = false
        ui.setContent { DPCallTheme { SettingsDialog(RelayStatus(2, 3), {}, {}, { closed = true }) } }
        ui.onNodeWithText(title(R.string.ui_about)).assertIsDisplayed()
        ui.onNodeWithText(title(R.string.done)).assertIsDisplayed()
        capture("settings", true)
        ui.onNodeWithText(title(R.string.ui_models)).performClick()
        ui.onNodeWithText(title(R.string.ui_denoise)).assertIsDisplayed()
        ui.onNodeWithContentDescription(title(R.string.ui_back)).performClick()
        ui.onNodeWithText(title(R.string.ui_notifications)).performClick()
        ui.onNodeWithText(title(R.string.phone_incoming_settings)).assertIsDisplayed()
        ui.onNodeWithContentDescription(title(R.string.ui_back)).performClick()
        ui.onNodeWithText(title(R.string.ui_network)).performClick()
        ui.onNodeWithText(title(R.string.turn_save)).assertDoesNotExist()
        ui.onNodeWithText(title(R.string.turn_title)).performScrollTo().performClick()
        ui.onNodeWithText(title(R.string.turn_save)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription(title(R.string.ui_back)).performClick()
        ui.runOnIdle { assertFalse(closed) }
        ui.onNodeWithText(title(R.string.done)).performClick()
        ui.runOnIdle { assertTrue(closed) }
    }

    @Test @Config(qualifiers = "ru-w320dp-h560dp-mdpi")
    fun narrowDialPadAllKeysRemainVisible() {
        ui.setContent { DPCallTheme { SimDialDialog(onDismiss = {}) } }
        for (c in "123456789*0#") ui.onNode(hasText("$c") and hasClickAction()).assertIsDisplayed()
        ui.onNodeWithContentDescription(title(R.string.phone_delete_digit)).assertIsDisplayed()
        capture("dial-small")
    }

    @Test @Config(qualifiers = "ru-w640dp-h320dp-land-mdpi")
    fun landscapeDialPadEditsWithoutScrolling() {
        ui.setContent { DPCallTheme(darkTheme = true) { SimDialDialog(onDismiss = {}) } }
        ui.onNodeWithText("#").assertIsDisplayed()
        for (c in "123") ui.onNode(hasText("$c") and hasClickAction()).assertIsDisplayed().performClick()
        ui.onNodeWithText("123").assertIsDisplayed()
        ui.onNodeWithContentDescription(title(R.string.phone_delete_digit)).assertIsDisplayed()
        capture("dial-landscape")
    }

    @Test @Config(qualifiers = "ru-w320dp-h560dp-mdpi")
    fun dialogLargeTypeKeepsActionsAndCanReachLastField() {
        var accepted = false
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                DPCallTheme(darkTheme = true) {
                    DpDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.sound_title)) },
                        text = { repeat(24) { Text("Строка " + it) } },
                        dismissButton = { TextButton(onClick = {}) { Text(stringResource(R.string.cancel)) } },
                        confirmButton = { Button(onClick = { accepted = true }) { Text(stringResource(R.string.done)) } })
                }
            }
        }
        ui.onNodeWithText("Строка 23").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(title(R.string.done)).assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(accepted) }
    }

    @Test @Config(qualifiers = "en-w320dp-h560dp-mdpi")
    fun largeEnglishSettingsKeepNavigationAndActions() {
        var closed = false
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                DPCallTheme(darkTheme = true) { SettingsDialog(RelayStatus(), {}, {}, { closed = true }) }
            }
        }
        ui.onNodeWithText(title(R.string.ui_about)).performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText(title(R.string.about_title)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription(title(R.string.ui_back)).performClick()
        ui.onNodeWithText(title(R.string.done)).performScrollTo().assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(closed) }
    }

    @Test fun contactMenuKeepsExactNumberAndDoesNotDial() {
        val rows = listOf("Анна Орлова", "Михаил Белов", "Ольга Соколова").mapIndexed { i, name ->
            PhoneContactCandidate(name, "+7 000 000-00-0$i", PhoneContactSource.MANUAL, favorite = i == 0)
        }
        var history: PhoneContactCandidate? = null
        var added = false
        ui.setContent {
            DPCallTheme {
                Scaffold(topBar = { HomeTopBar({}, {}, {}) },
                    bottomBar = { HomeNavigation(HomeLayout(), HomeTab.CONTACTS.id, 3, 0, {}, {}, onAdd = { added = true }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReadinessBanner(Readiness.READY, null, null, Restriction.NONE, toggleRooms = {}) {}
                        PhoneTools({}, {})
                        OwnCodeCard(false, {}, {}, {})
                        Column { DirectorySearch("", ContactDirectorySearch.Filter.ALL, false, {}, {}, {}) }
                        for (row in rows) DirectoryPhoneCard(PhoneContactImport.Group(row.number, listOf(row)), true,
                            {}, { error("unexpected dial") }, { history = it }, {})
                    }
                }
            }
        }
        ui.onNodeWithText(rows[1].name).assertIsDisplayed()
        ui.onNodeWithText(rows.last().name).assertIsDisplayed()
        capture("contacts")
        ui.onNodeWithContentDescription(title(R.string.add_contact)).performClick()
        ui.runOnIdle { assertTrue(added) }
        ui.onNodeWithContentDescription(title(R.string.ui_actions) + " · " + rows[1].number).performClick()
        ui.onNodeWithText(title(R.string.contact_history_title)).performClick()
        ui.runOnIdle { assertEquals(rows[1], history) }
    }

    @Test @Config(qualifiers = "ru-w320dp-h560dp-mdpi")
    fun topNavigationKeepsDialAndRespectsHiddenContactShortcut() {
        var visible by mutableStateOf(true)
        var dialed = false
        ui.setContent {
            DPCallTheme {
                Scaffold(topBar = {
                    HomeNavigation(HomeLayout(bottomNavigation = false, showAddContact = visible),
                        HomeTab.CONTACTS.id, 3, 0, {}, { dialed = true },
                        onAdd = { visible = false }, phoneDirectory = true)
                }) { padding -> Box(Modifier.padding(padding)) }
            }
        }
        ui.onNodeWithContentDescription(title(R.string.phone_contacts_title)).assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription(title(R.string.phone_contacts_title)).assertDoesNotExist()
        ui.onNodeWithContentDescription(title(R.string.sim_dial_title)).assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(dialed) }
    }

    @Test fun archiveShowsRecordingAndTranscriptOnFirstScreen() {
        val rows = listOf("Обсуждение проекта", "Встреча в пятницу", "Доставка").map {
            ArchiveRecording(UUID.randomUUID(), it, 1_234_567L, "a".repeat(64), 1716550000000L, null)
        }
        var selected: ArchiveRecording? = null
        val activity = ui.activity
        ui.setContent {
            DPCallTheme(darkTheme = true) {
                Scaffold(topBar = {
                    ArchiveTopBar(true, false, true, false, false, {}, {}, {}, {}, {})
                }) { padding ->
                    ArchiveBody(padding, rememberScrollState()) { modifier ->
                        ArchiveModeSelector(true, false, false, false, {}, {}, {})
                        ArchiveRecordingsPanel(modifier, activity, rows, false, true, null,
                            {}, {}, {}, { error("unexpected playback") }, { selected = it }, null, false, {}, {})
                    }
                }
            }
        }
        ui.onAllNodesWithText(title(R.string.archive_transcript))[0].assertIsDisplayed()
        capture("archive")
        ui.onAllNodesWithText(title(R.string.archive_transcript))[0].performClick()
        ui.runOnIdle { assertEquals(rows.first(), selected) }
    }
}
