// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.Manifest
import android.app.Application
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class PlaybackWaveformUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun noPermissionPromptUntilRequested() {
        shadowOf(ui.activity.application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        ui.setContent { MaterialTheme { Column { PlaybackWaveformControl(null, true, "00:12 / 02:45") } } }
        ui.onNodeWithText("Волна").assertIsOff()
        ui.onNodeWithText("Запросить доступ").assertDoesNotExist()
        ui.onNodeWithText("Волна").performClick().assertIsOff()
        ui.onNodeWithText("Запросить доступ").assertExists()
        ui.onNodeWithText("00:12 / 02:45").assertExists()
    }

    @Test fun optInIsLocalToOnePlayer() {
        shadowOf(ui.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val players = List(2) { MediaPlayer() }
        var index by mutableIntStateOf(0)
        try {
            ui.setContent {
                MaterialTheme { Column { PlaybackWaveformControl(players[index], false, "00:12 / 02:45") } }
            }
            ui.onNodeWithText("Волна").assertIsOff().performClick().assertIsOn()
            ui.onNodeWithText("Волна").performClick().assertIsOff().performClick().assertIsOn()
            ui.runOnIdle { index = 1 }
            ui.onNodeWithText("Волна").assertIsOff()
        } finally {
            players.forEach { it.release() }
        }
    }

    // Let Robolectric commit the Compose state change before waiting on the IO worker.
    private fun awaitEffect(condition: () -> Boolean) {
        ui.waitForIdle()
        ui.waitUntil(5000, condition)
    }

    @Test
    @Config(shadows = [TestEffect::class])
    fun attachesOnlyForVisiblePlaybackAndReleasesOnPauseAndDisable() {
        shadowOf(ui.activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val player = MediaPlayer().apply { audioSessionId = 51 }
        var active by mutableStateOf(false)
        var focused by mutableStateOf(true)
        val window = object : WindowInfo { override val isWindowFocused get() = focused }
        try {
            ui.setContent {
                CompositionLocalProvider(LocalWindowInfo provides window) {
                    MaterialTheme { Column { PlaybackWaveformControl(player, active, "00:12 / 02:45") } }
                }
            }
            ui.onNodeWithText("Волна").performClick().assertIsOn()
            ui.runOnIdle { assertEquals(0, TestEffect.session); active = true }
            awaitEffect { TestEffect.reads > 0 }
            assertEquals(51, TestEffect.session)
            ui.runOnIdle { active = false }
            awaitEffect { TestEffect.released == 1 }
            ui.runOnIdle { active = true }
            awaitEffect { TestEffect.opened == 2 }
            ui.runOnIdle { focused = false }
            awaitEffect { TestEffect.released == 2 }
            ui.runOnIdle { focused = true }
            awaitEffect { TestEffect.opened == 3 }
            ui.onNodeWithText("Волна").performClick().assertIsOff()
            awaitEffect { TestEffect.released == 3 }
        } finally {
            player.release()
        }
    }

    @Implements(Visualizer::class)
    class TestEffect {
        companion object {
            @Volatile var session = 0
            @Volatile var reads = 0
            @Volatile var released = 0
            @Volatile var opened = 0
            @JvmStatic @Implementation fun __staticInitializer__() {}
        }
        @Implementation fun __constructor__(id: Int) { session = id; opened++ }
        @Implementation fun getEnabled() = false
        @Implementation fun setCaptureSize(size: Int) = if (size == 256) 0 else -1
        @Implementation fun setScalingMode(mode: Int) = if (mode == Visualizer.SCALING_MODE_AS_PLAYED) 0 else -1
        @Implementation fun setEnabled(enabled: Boolean) = 0
        @Implementation fun getWaveForm(samples: ByteArray): Int {
            samples.fill(148.toByte())
            reads++
            return 0
        }
        @Implementation fun release() { released++ }
    }
}
