// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.webrtc.PreviewAudio
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class ArchiveComparisonUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun noMicRequiredExplicitPlaybackAndStopWithLargeText() {
        shadowOf(ui.activity.application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val audio = object : PreviewAudio {
            var heard: ShortArray? = null
            override suspend fun record(samples: ShortArray) = error("Unexpected recording")
            override suspend fun play(samples: ShortArray) {
                heard = samples
                awaitCancellation()
            }
        }
        lateinit var panel: ArchiveSoundComparison
        var opened by mutableStateOf(true)
        ui.setContent {
            val scope = rememberCoroutineScope()
            val sample = remember {
                ArchiveSoundComparison(63000, scope, audio, null) { true }.also { panel = it }
            }
            LaunchedEffect(sample) { sample.prepare { data, _ -> data.fill(1000); 16000 } }
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.35f)) {
                    if (opened) ArchiveComparisonDialog(sample) { sample.close(); opened = false }
                }
            }
        }
        ui.waitUntil(10000) { !panel.loading }
        ui.onNodeWithText("1:03", substring = true).assertExists()
        ui.onNodeWithText("Слушать с RNNoise").assertDoesNotExist()
        ui.onNodeWithText("Выравнивать громкость голоса").performScrollTo().performClick()
        ui.runOnIdle { assertNull(audio.heard) }
        ui.onNodeWithText("Слушать оригинал").performScrollTo().performClick()
        ui.runOnIdle { assertArrayEquals(ShortArray(16000) { 1000 }, audio.heard) }
        ui.onNodeWithText("Остановить").performClick()
        ui.runOnIdle { assertTrue(audio.heard!!.all { it.toInt() == 0 }) }
        ui.onNodeWithText("Усиленное шумоподавление").performScrollTo().performClick()
        ui.waitUntil(10000) { (audio.heard?.last()?.toInt() ?: 0) in 1001..1600 }
        ui.onNodeWithText("Закрыть").performClick()
        ui.runOnIdle {
            assertFalse(panel.session.ready)
            assertTrue(audio.heard!!.all { it.toInt() == 0 })
        }
    }
}
