// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.data.CallSoundPreferences
import com.dpsmpx.dpcall.ui.call.CallSoundEditor
import com.dpsmpx.dpcall.webrtc.CallSound
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class CallSoundUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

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
}
