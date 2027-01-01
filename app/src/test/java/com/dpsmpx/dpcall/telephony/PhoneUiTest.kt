// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.view.Display
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.lifecycle.Lifecycle
import com.dpsmpx.dpcall.audio.CallWaves
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.robolectric.Shadows.shadowOf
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
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.webrtc.SoundChannel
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
        ui.onNodeWithContentDescription("Звук SIM").assertIsDisplayed()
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

    @Test fun rootIsAnExplicitChoiceAndProbeDoesNotOfferUnverifiedFilters() {
        val target=SimTarget(UUID.randomUUID(),UUID.randomUUID(),"ear",ManagedAudioKind.EARPIECE)
        ui.setContent { DPCallTheme {
            SimSoundPanel(SimDisplay(target,SimStatus.NO_PATH,mapOf(OemVoice.FLUENCE to true,OemVoice.HD to false))) {}
        } }
        ui.onNodeWithText("Максимальный").assertDoesNotExist()
        ui.onNodeWithText("Применить без root").assertIsNotEnabled()
        ui.onNodeWithText("HD Voice · обработка речи").performClick()
        ui.onNodeWithText("Применить без root").assertIsEnabled()
        ui.onNodeWithText("Проверить с root").performScrollTo().performClick()
        ui.onNodeWithText("Только сейчас").assertIsDisplayed()
        ui.onNodeWithText("Отмена").performClick()
        ui.onNodeWithText("Только сейчас").assertDoesNotExist()
    }

    @Test fun simNeuralPresetsRequireVerifiedPathAndInstalledModel() {
        val target=SimTarget(UUID.randomUUID(),UUID.randomUUID(),"ear",ManagedAudioKind.EARPIECE)
        val view=mutableStateOf(SimDisplay(target,SimStatus.READY,mask=3,root=true))
        ui.setContent { DPCallTheme { SimSoundPanel(view.value) {} } }
        ui.onNodeWithText("Максимальный").assertIsNotEnabled()
        ui.runOnIdle { view.value=view.value.copy(installed=true) }
        ui.onNodeWithText("Максимальный").performScrollTo().performClick()
        ui.onNodeWithText("Применить с root").performScrollTo().performClick()
        ui.onNodeWithText("Только сейчас").assertIsDisplayed()
    }

    @Test fun reviewSavesTheNextChoiceWithoutReopeningRoot() {
        val hd=SimProfile(setOf(OemVoice.HD))
        val trial=SimTrial(UUID.randomUUID(), hd, listOf(hd,SimProfile()))
        val prefs=ui.activity.simPrefs()
        prefs.edit().putInt("mode",hd.code).apply()
        SimSound.review.value=trial
        try {
            ui.setContent { DPCallTheme { SimReviewPrompt() } }
            ui.onNodeWithText("Звук хороший").performClick()
            ui.onNodeWithText("Лёгкий · системный звук").performScrollTo().performClick()
            ui.onNodeWithText("Сохранить").performClick()
            ui.runOnIdle {
                assertNull(SimSound.review.value)
                assertEquals(1,prefs.getInt("review_${hd.code}",0))
                assertEquals(0,prefs.getInt("mode",-1))
            }
        } finally {
            SimSound.review.value=null
            prefs.edit().clear().apply()
        }
    }

    private fun awaitWave(condition: () -> Boolean) {
        ui.waitForIdle()
        ui.waitUntil(3000, condition)
    }

    private fun feedWave(waves: CallWaves) {
        if (System.getenv("DPCALL_PHONE_SHOTS") == null) return
        val frame = ByteBuffer.allocateDirect(640).order(ByteOrder.nativeOrder())
        repeat(48) { n ->
            val amplitude = 26000 * kotlin.math.sin(n * .32) * kotlin.math.cos(n * .72)
            repeat(160) { frame.putFloat(it * 4, (amplitude * kotlin.math.sin(it * .12)).toFloat()) }
            waves.incoming!!.offer(frame, 160)
            ui.mainClock.advanceTimeBy(80)
        }
        ui.waitForIdle()
    }

    @Test fun internetWaveStopsWhenHiddenMutedOrHeldAndDoesNotTransferToNextPeer() {
        val waves = CallWaves()
        val peer = waves.incoming!!
        val mic = waves.microphone!!
        val focus = mutableStateOf(true)
        val window = object : WindowInfo { override val isWindowFocused get() = focus.value }
        val state = mutableStateOf(CallUiState(state = CallState.CONNECTED, contactName = "Анна Орлова",
            connectedAt = 1L, recordingAvailable = true))
        val current = mutableStateOf(waves)
        ui.setContent { CompositionLocalProvider(LocalWindowInfo provides window) {
            DPCallTheme { CallScreen(state.value, {}, {}, current.value) }
        } }
        assertFalse(peer.observing || mic.observing)
        ui.onNodeWithText("Волна").assertIsDisplayed().performClick()
        awaitWave { peer.observing && !mic.observing }
        feedWave(waves)
        capture("internet-wave")
        ui.onNodeWithContentDescription("Показать свой микрофон").performClick()
        awaitWave { mic.observing && !peer.observing }
        ui.runOnIdle { state.value = state.value.copy(isMuted = true) }
        awaitWave { !mic.observing && !peer.observing }
        ui.onNodeWithText("Волна на паузе").assertExists()
        ui.runOnIdle { state.value = state.value.copy(isMuted = false) }
        awaitWave { mic.observing }
        ui.runOnIdle { focus.value = false }
        awaitWave { !mic.observing }
        ui.runOnIdle { focus.value = true }
        awaitWave { mic.observing }
        ui.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        awaitWave { !mic.observing && !peer.observing }
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitWave { mic.observing }
        ui.runOnIdle { state.value = state.value.copy(isOnHold = true) }
        awaitWave { !mic.observing && !peer.observing }
        ui.runOnIdle { state.value = state.value.copy(isOnHold = false) }
        awaitWave { mic.observing }
        ui.runOnIdle { state.value = state.value.copy(isReconnecting = true) }
        awaitWave { !mic.observing && !peer.observing }
        ui.runOnIdle { state.value = state.value.copy(isReconnecting = false) }
        awaitWave { mic.observing }
        ui.runOnIdle { current.value = CallWaves() }
        ui.onNodeWithText("Волна").assertExists()
        assertFalse(mic.observing || current.value.microphone!!.observing || current.value.incoming!!.observing)
    }

    @Test fun simWaveRequiresActivePcmAndStopsOnDisplayOffLockAndKeypad() {
        val call = ManagedCallSnapshot(UUID.randomUUID(), ManagedCallPhase.ACTIVE,
            number = "+7 900 123-45-67", contactName = "Анна Орлова", canHold = true,
            timing = ManagedCallTiming(startedAtMs = 0L))
        val owner = UUID.randomUUID()
        val audio = ManagedAudioSnapshot("ear", listOf(ManagedAudioEndpoint("ear", ManagedAudioKind.EARPIECE),
            ManagedAudioEndpoint("speaker", ManagedAudioKind.SPEAKER)), muted = false)
        val state = ManagedCallUiSnapshot(owner, listOf(call), audio)
        val window = object : WindowInfo { override val isWindowFocused = true }
        val waves = CallWaves(send = false)
        val peer = waves.incoming!!
        val locked = mutableStateOf(false)
        val sim = mutableStateOf(SimDisplay(simTarget(state, true), SimStatus.READY, mask = SIM_RX))
        ui.setContent { CompositionLocalProvider(LocalWindowInfo provides window) {
            DPCallTheme {
                ManagedPhone(state, call, locked.value, true, false, 0, {}, sim.value)
            }
        } }
        ui.onNodeWithText("Волна").assertDoesNotExist()
        val profile = SimProfile(pcm = CallSound(microphone = SoundChannel(NoiseLevel.OFF)))
        ui.runOnIdle { sim.value = sim.value.copy(status = SimStatus.LIVE, active = profile, waves = waves) }
        ui.onNodeWithText("Волна").assertIsDisplayed().performClick()
        awaitWave { peer.observing }
        ui.onNodeWithContentDescription("Показать свой микрофон").assertDoesNotExist()
        feedWave(waves)
        capture("sim-wave")
        val screen = shadowOf(ui.activity.window.decorView.display)
        ui.runOnIdle { screen.setState(Display.STATE_OFF) }
        awaitWave { !peer.observing }
        ui.runOnIdle { screen.setState(Display.STATE_ON) }
        awaitWave { peer.observing }
        ui.onNodeWithContentDescription("Скрыть волну").performClick()
        awaitWave { !peer.observing }
        ui.onNodeWithText("Волна").performClick()
        awaitWave { peer.observing }
        ui.onNodeWithContentDescription("Клавиши").performClick()
        awaitWave { !peer.observing }
        ui.onNodeWithContentDescription("Клавиши").performClick()
        ui.onNodeWithText("Волна").performClick()
        awaitWave { peer.observing }
        ui.runOnIdle { locked.value = true }
        awaitWave { !peer.observing }
        ui.onNodeWithText("Волна").assertDoesNotExist()
    }
}
