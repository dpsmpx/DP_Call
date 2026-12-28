// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.ui.call.CallSoundEditor
import com.dpsmpx.dpcall.ui.call.VoicePreviewControls
import com.dpsmpx.dpcall.ui.call.VoicePreviewSession
import com.dpsmpx.dpcall.webrtc.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class VoicePreviewUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun noPreviewOnCallOrFeedbackScreens() {
        var review by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                CallSoundEditor(CallSound.LIGHT, review = review, onDismiss = {}, onApply = { _, _ -> true })
            }
        }
        compose.onNodeWithText("Проба голоса").assertDoesNotExist()
        compose.runOnIdle { review = true }
        compose.onNodeWithText("Проба голоса").assertDoesNotExist()
    }

    @Test fun explicitCaptureThenSwitchDraftAndDeleteWithoutReRecording() {
        var sound by mutableStateOf(CallSound.LIGHT)
        var captures = 0
        var installed by mutableStateOf(false)
        val audio = object : PreviewAudio {
            override suspend fun record(samples: ShortArray) {
                captures++
                samples.fill(1200)
            }
            override suspend fun play(samples: ShortArray) = error("No automatic playback")
        }
        compose.setContent {
            MaterialTheme {
                val scope = rememberCoroutineScope()
                val session = remember { VoicePreviewSession(scope, audio) }
                androidx.compose.foundation.layout.Column {
                    VoicePreviewControls(sound, session, allowed = true, denied = false, rnnoiseReady = installed) {
                        session.start(PreviewAction.RECORD, sound)
                    }
                }
            }
        }
        compose.runOnIdle { assertEquals(0, captures) }
        compose.onNodeWithText("Записать 4 секунды").performClick()
        compose.onNodeWithText("Слушать оригинал").assertExists()
        compose.onNodeWithText("С фильтрами собеседника").assertExists()
        compose.onNodeWithText("С фильтрами микрофона").assertDoesNotExist()
        compose.onNodeWithText("Слушать с RNNoise").assertDoesNotExist()
        compose.runOnIdle { installed = true }
        compose.onNodeWithText("Слушать с RNNoise").assertExists()
        compose.runOnIdle { sound = CallSound.STRONG; installed = false }
        compose.onNodeWithText("Слушать с RNNoise").assertDoesNotExist()
        compose.onNodeWithText("С фильтрами микрофона").assertExists()
        compose.onNodeWithText("Удалить пробу").performClick()
        compose.onNodeWithText("Слушать оригинал").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, captures) }
    }
}
