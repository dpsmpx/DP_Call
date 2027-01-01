// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.data.CallSoundPreferences
import com.dpsmpx.dpcall.ui.call.CallSoundEditor
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.NeuralStatus
import com.dpsmpx.dpcall.webrtc.CallState
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.ui.call.CallScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class CallSoundUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun unavailableModelCannotBeSelectedAndButtonsKeepPreviousChoice() {
        compose.setContent {
            MaterialTheme {
                CallSoundEditor(CallSound.LIGHT, onDismiss = {}, onApply = { _, _ -> true })
            }
        }
        compose.onNodeWithText("Сбалансированный").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Максимальный").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Лёгкий").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Настроить каждое направление").performScrollTo().performClick()
        compose.onAllNodesWithText("RNNoise · нейросеть").assertCountEquals(2)
        compose.onNodeWithText("Скрыть раздельные настройки").performScrollTo().performClick()
        compose.onNodeWithText("RNNoise · нейросеть").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "ru-w390dp-h844dp-mdpi")
    fun conversationShowsActualFilterAndReasonForFallback() {
        var state by mutableStateOf(CallUiState(state = CallState.CONNECTED, contactName = "Анна",
            sound = CallSound.MAXIMUM, neuralStatus = NeuralStatus.ACTIVE))
        compose.setContent { CallScreen(state, {}, {}) }
        compose.onNodeWithText("RNNoise · оба направления").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(neuralStatus = NeuralStatus.HOT) }
        compose.onNodeWithText("Лёгкий · перегрев устройства").assertIsDisplayed()
        compose.onNodeWithText("Звук · Лёгкий").assertIsDisplayed()
        compose.onNodeWithText("RNNoise · оба направления").assertDoesNotExist()
    }

    @Test fun feedbackAndNextModeAreIndependent() {
        val prefs = compose.activity.getSharedPreferences("test_sound_new", Context.MODE_PRIVATE)
        val settings = CallSoundPreferences(prefs)
        assertEquals(CallSound.LIGHT, settings.current)
        compose.setContent {
            MaterialTheme {
                CallSoundEditor(CallSound.LIGHT, review = true, onDismiss = {}, onApply = { next, rating ->
                    settings.finishReview(CallSound.LIGHT, rating, next)
                    true
                })
            }
        }
        compose.onNodeWithText("Слышен фоновый шум").performScrollTo().performClick()
        compose.onNodeWithText("Собеседник плохо меня слышал").performScrollTo().performClick()
        compose.onNodeWithText("Лёгкий").assertIsSelected()
        compose.onNodeWithText("Усиленный").performScrollTo().performClick()
        compose.onNodeWithText("Сохранить").performClick()
        compose.runOnIdle {
            assertEquals(CallSound.STRONG, CallSoundPreferences(prefs).current)
            assertTrue(CallSoundPreferences(prefs).reviewed(CallSound.LIGHT))
            assertFalse(CallSoundPreferences(prefs).reviewed(CallSound.STRONG))
            assertEquals(10, prefs.getInt("p2p_review_v1_" + CallSound.LIGHT.code, -1))
        }
    }

    @Test fun skipKeepsLegacyChoiceAndSuppressesAnotherPrompt() {
        val prefs = compose.activity.getSharedPreferences("test_sound_upgrade", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("noise_suppression", false).apply()
        val settings = CallSoundPreferences(prefs)
        val tried = settings.current
        assertEquals(CallSound.ORIGINAL, tried)
        compose.setContent {
            MaterialTheme {
                CallSoundEditor(tried, review = true,
                    onDismiss = { settings.finishReview(tried, 0, tried) },
                    onApply = { _, _ -> error("Unexpected apply") })
            }
        }
        compose.onNodeWithText("Усиленный").performScrollTo().performClick()
        compose.onNodeWithText("Пропустить").performClick()
        compose.runOnIdle {
            assertTrue(CallSoundPreferences(prefs).reviewed(tried))
            assertEquals(tried, CallSoundPreferences(prefs).current)
        }
    }

    @Test fun automaticModeCanBeSavedWithoutWeightsAndChangedManually() {
        val settings = CallSoundPreferences(compose.activity.getSharedPreferences("auto", Context.MODE_PRIVATE))
        compose.setContent {
            MaterialTheme {
                CallSoundEditor(CallSound.LIGHT, onDismiss = {}, onApply = { next, _ ->
                    settings.current = next
                    true
                })
            }
        }
        compose.onNodeWithText("Автоматический").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.sound_apply)).performClick()
        compose.runOnIdle { assertEquals(CallSound.AUTOMATIC, settings.current) }
        compose.onNodeWithText("Настроить каждое направление").performScrollTo().performClick()
        compose.onAllNodesWithText(compose.activity.getString(R.string.sound_noise_light))[0].performScrollTo().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.sound_apply)).performClick()
        compose.runOnIdle { assertEquals(CallSound.LIGHT, settings.current) }
    }
}
