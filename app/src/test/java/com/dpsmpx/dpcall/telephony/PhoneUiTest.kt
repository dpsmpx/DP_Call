// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.ui.ArchiveTestApplication
import com.dpsmpx.dpcall.ui.call.IncomingPage
import com.dpsmpx.dpcall.ui.call.CallScreen
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.webrtc.CallState
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = ArchiveTestApplication::class, sdk = [30], qualifiers = "ru-w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun capture(file: String) {
        val dir = System.getenv("DPCALL_PHONE_SHOTS") ?: return
        val image = ui.runOnIdle {
            val root = ui.activity.window.decorView
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
        File(dir, "$file.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun keypadEditsWithoutPlacingCall() {
        ui.setContent { DPCallTheme { SimDialDialog(onDismiss = {}) } }
        for (c in "79001234567") ui.onNode(hasText("$c") and hasClickAction()).assertIsDisplayed().performClick()
        ui.onNodeWithText("79001234567").assertIsDisplayed()
        capture("dial")
        ui.onNodeWithContentDescription("Удалить цифру").performClick()
        ui.onNodeWithText("7900123456").assertIsDisplayed()
    }

    @Test fun incomingHidesIdentityOnLockAndActiveShowsKeypad() {
        val locked = mutableStateOf(false)
        val call = mutableStateOf(ManagedCallSnapshot(UUID.randomUUID(), ManagedCallPhase.RINGING,
            number = "+7 900 123-45-67", contactName = "Анна Орлова", canHold = true))
        val owner = UUID.randomUUID()
        val audio = ManagedAudioSnapshot("ear", listOf(ManagedAudioEndpoint("ear", ManagedAudioKind.EARPIECE),
            ManagedAudioEndpoint("speaker", ManagedAudioKind.SPEAKER)), muted = false)
        ui.setContent {
            DPCallTheme {
                ManagedPhone(ManagedCallUiSnapshot(owner, listOf(call.value), audio), call.value, locked.value,
                    audioAllowed = true, showKeypad = false, generation = 0, minimize = {})
            }
        }
        ui.onNodeWithText("Анна Орлова").assertIsDisplayed()
        ui.onNodeWithContentDescription("Ответить").assertIsDisplayed().assertIsEnabled()
        ui.onNodeWithContentDescription("Отклонить").assertIsDisplayed().assertIsEnabled()
        capture("incoming")
        ui.runOnIdle { locked.value = true }
        ui.onNodeWithText("Анна Орлова").assertDoesNotExist()
        ui.onNodeWithText("+7 900 123-45-67").assertDoesNotExist()
        ui.runOnIdle {
            locked.value = false
            call.value = call.value.copy(phase = ManagedCallPhase.ACTIVE, timing = ManagedCallTiming(startedAtMs = 0L))
        }
        ui.onNodeWithContentDescription("Завершить").assertIsDisplayed().assertIsEnabled()
        capture("active")
        ui.onNodeWithContentDescription("Клавиши").performClick()
        ui.onNodeWithText("#").assertIsDisplayed()
    }

    @Test fun internetConversationKeepsSoundControlsAndRecording() {
        val state = CallUiState(state = CallState.CONNECTED, contactName = "Анна Орлова",
            connectedAt = 1L, recordingAvailable = true)
        ui.setContent { DPCallTheme { CallScreen(state, {}, {}) } }
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.hang_up)).assertIsDisplayed()
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.microphone)).assertIsDisplayed()
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.route_speaker)).assertIsDisplayed()
        ui.onNodeWithText(ui.activity.getString(R.string.recording_local_request)).assertIsEnabled()
        capture("internet")
    }

    @Test @Config(qualifiers = "ru-w640dp-h320dp-land-mdpi")
    fun internetLandscapeActions() {
        var answer = false
        var decline = false
        ui.setContent { IncomingPage("Анна", null, false, {}, { answer = true }, { decline = true }) }
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.accept))
            .assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(answer); assertFalse(decline) }
    }
}
