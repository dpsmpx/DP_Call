// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import com.dpsmpx.dpcall.ui.MainActivity
import com.dpsmpx.dpcall.webrtc.CallState
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30, 35])
class CallControlTest {
    private val app = RuntimeEnvironment.getApplication()
    private val initial = CallManager.uiState.value
    private val generation = CallManager.generation
    private val connected = CallUiState(state = CallState.CONNECTED, contactName = "Test contact", contactCode = "private")
    private val incoming = connected.copy(state = CallState.RINGING, isIncoming = true)
    private val receiver = CallActionReceiver()

    @Before fun init() {
        CallNotifications.ensureChannels(app)
        if (Build.VERSION.SDK_INT >= 33) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(NotificationManager::class.java)!!).setNotificationsEnabled(true)
    }

    @After fun reset() {
        CallManager.generation = generation
        CallManager._uiState.value = initial
        CallNotifications.cancelDirect(app)
    }

    private fun Notification.button(action: String): PendingIntent =
        actions.orEmpty().mapNotNull { it.actionIntent }.single { shadowOf(it).savedIntent.action == action }

    @Test fun delayedButtonsNeverControlTheNextCallEvenToTheSamePerson() {
        val states = mapOf(
            CallNotificationAction.DECLINE to incoming,
            CallNotificationAction.HANG_UP to connected,
            CallNotificationAction.MUTE to connected,
            CallNotificationAction.UNMUTE to connected.copy(isMuted = true)
        )
        fun notifications() = states.mapValues { CallNotifications.build(app, it.value) }
        val old = notifications()
        CallManager.generation++
        val next = notifications()
        for ((command, call) in states) {
            CallManager._uiState.value = call
            val previousButton = old.getValue(command).button(command.action)
            val button = next.getValue(command).button(command.action)
            assertNotEquals(previousButton, button)
            assertTrue(shadowOf(button).isImmutable)
            val intent = shadowOf(button).savedIntent
            assertEquals(command, CallNotificationAction.resolve(intent, CallManager.generation, call))
            assertFalse(intent.toUri(0).contains(call.contactCode))
            assertFalse(intent.toUri(0).contains(call.contactName))
            assertFalse(intent.toUri(0).contains(CallManager.answerToken))
            receiver.onReceive(app, shadowOf(previousButton).savedIntent)
            assertEquals(call, CallManager.uiState.value)
        }
        val answer = old.getValue(CallNotificationAction.DECLINE).button(MainActivity.ACTION_ANSWER)
        assertNotEquals(answer, next.getValue(CallNotificationAction.DECLINE).button(MainActivity.ACTION_ANSWER))
        assertEquals(generation, shadowOf(answer).savedIntent.getIntExtra(MainActivity.EXTRA_RING, -1))
        assertEquals(CallManager.answerToken, shadowOf(answer).savedIntent.getStringExtra(MainActivity.EXTRA_ANSWER_TOKEN))
    }

    @Test fun duplicateMuteAndUnmuteAreIdempotent() {
        CallManager._uiState.value = connected
        val mute = CallNotifications.build(app, connected).button(CallNotificationAction.MUTE.action)
        repeat(2) {
            receiver.onReceive(app, shadowOf(mute).savedIntent)
            assertTrue(CallManager.uiState.value.isMuted)
        }
        val unmute = CallNotifications.build(app, CallManager.uiState.value).button(CallNotificationAction.UNMUTE.action)
        assertNotEquals(mute, unmute)
        repeat(2) {
            receiver.onReceive(app, shadowOf(unmute).savedIntent)
            assertFalse(CallManager.uiState.value.isMuted)
        }
    }

    @Test fun controlsRequireLiveSessionAndCompatiblePhase() {
        for (command in CallNotificationAction.entries) {
            val action = Intent(command.action)
            assertNull(CallNotificationAction.resolve(action, generation, connected))
            action.data = Uri.parse("dpcall://call/old-process/$generation")
            assertNull(CallNotificationAction.resolve(action, generation, connected))
            action.data = notificationCallUri(generation)
            for (phase in CallState.entries) {
                val expected = when (command) {
                    CallNotificationAction.DECLINE -> phase == CallState.RINGING
                    CallNotificationAction.HANG_UP -> phase in setOf(CallState.CREATING_OFFER, CallState.CREATING_ANSWER,
                        CallState.WAITING_FOR_ANSWER, CallState.CONNECTING, CallState.CONNECTED)
                    else -> phase == CallState.CONNECTED
                }
                val state = connected.copy(state = phase, isMuted = command == CallNotificationAction.UNMUTE)
                assertEquals(expected, CallNotificationAction.resolve(action, generation, state) == command)
            }
        }
        val answer = Intent(MainActivity.ACTION_ANSWER, notificationCallUri(generation))
        assertNull(CallNotificationAction.resolve(answer, generation, incoming))
    }

    @Test fun directFallbackMovesFromIncomingToOngoingAndIsRemoved() {
        val nm = app.getSystemService(NotificationManager::class.java)!!
        CallNotifications.notifyDirect(app, incoming)
        val alert = nm.activeNotifications.single().notification
        assertEquals(app.fullScreenAllowed(), alert.fullScreenIntent != null)
        assertTrue(shadowOf(alert.button(MainActivity.ACTION_ANSWER)).isActivity)
        CallNotifications.notifyDirect(app, connected)
        val ongoing = nm.activeNotifications.single().notification
        assertNull(ongoing.fullScreenIntent)
        assertEquals(MainActivity.ACTION_SHOW_CALL, shadowOf(ongoing.contentIntent).savedIntent.action)
        assertTrue(shadowOf(ongoing.button(CallNotificationAction.HANG_UP.action)).isBroadcast)
        CallNotifications.cancelDirect(app)
        assertTrue(nm.activeNotifications.isEmpty())
    }

    @Test fun dedicatedHeadsetKeysNeverDoTheOpposite() {
        assertEquals(HeadsetAction.REJECT, headsetAction(KeyEvent.KEYCODE_ENDCALL, CallState.RINGING))
        assertEquals(HeadsetAction.END, headsetAction(KeyEvent.KEYCODE_ENDCALL, CallState.CONNECTED))
        assertEquals(HeadsetAction.ANSWER, headsetAction(KeyEvent.KEYCODE_CALL, CallState.RINGING))
        assertNull(headsetAction(KeyEvent.KEYCODE_CALL, CallState.CONNECTED))
        assertEquals(HeadsetAction.ANSWER, headsetAction(KeyEvent.KEYCODE_HEADSETHOOK, CallState.RINGING))
        assertEquals(HeadsetAction.END, headsetAction(KeyEvent.KEYCODE_HEADSETHOOK, CallState.CONNECTED))
        for (phase in listOf(CallState.IDLE, CallState.ENDED, CallState.FAILED)) {
            assertNull(headsetAction(KeyEvent.KEYCODE_HEADSETHOOK, phase))
            assertNull(headsetAction(KeyEvent.KEYCODE_ENDCALL, phase))
        }
    }
}
