// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.view.WindowManager
import android.view.inspector.WindowInspector
import com.dpsmpx.dpcall.archive.ui.ArchiveTestApplication
import com.dpsmpx.dpcall.webrtc.CallState
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(application = ArchiveTestApplication::class, sdk = [30])
class IncomingWindowTest {
    private val app = RuntimeEnvironment.getApplication()
    private val nm = app.getSystemService(NotificationManager::class.java)!!
    private val lock = app.getSystemService(KeyguardManager::class.java)!!
    private val window = IncomingWindow(false, CallNotifications.CHANNEL_INCOMING)
    private var launches = 0

    @Before fun init() {
        CallNotifications.ensureChannels(app)
        shadowOf(nm).setNotificationsEnabled(true)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        shadowOf(lock).setKeyguardLocked(false)
        ShadowSettings.setCanDrawOverlays(true)
    }

    private fun show(key: Int, valid: Boolean = true) {
        window.show(app, key, "Contact", current = { valid },
            answer = { fail() }, decline = { fail() }, systemDialer = { launches++ })
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun windows() = WindowInspector.getGlobalWindowViews().filter {
        (it.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    }

    @After fun cleanup() { window.reset() }

    @Test fun attachesOnlyOnceAndClosesOnScreenOffOrActivityResume() {
        show(1)
        val params = windows().single().layoutParams as WindowManager.LayoutParams
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, params.height)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, params.width)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        show(1)
        assertEquals(1, windows().size)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(windows().isEmpty())
        show(1)
        assertTrue(windows().isEmpty())
        show(2)
        assertEquals(1, windows().size)
        window.foreground(true)
        assertTrue(windows().isEmpty())
        show(3)
        assertTrue(windows().isEmpty())
        window.foreground(false)
        show(4)
        window.reset()
        assertTrue(windows().isEmpty())
    }

    @Test fun honorsUserSettingsAndStaleCall() {
        ShadowSettings.setCanDrawOverlays(false)
        show(1)
        show(1)
        assertEquals(1, launches)
        show(2, false)
        shadowOf(lock).setKeyguardLocked(true)
        show(3)
        shadowOf(lock).setKeyguardLocked(false)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        show(4)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        shadowOf(nm).setNotificationsEnabled(false)
        show(5)
        assertEquals(1, launches)
        assertTrue(windows().isEmpty())
    }

    @Test fun internetFullScreenIntentOnlyWhenIncomingAndAlertsEnabled() {
        val ringing = CallUiState(state = CallState.RINGING, contactName = "Contact")
        assertNotNull(CallNotifications.build(app, ringing).fullScreenIntent)
        assertNull(CallNotifications.build(app, ringing.copy(state = CallState.CONNECTED)).fullScreenIntent)
        shadowOf(nm).setNotificationsEnabled(false)
        assertNull(CallNotifications.build(app, ringing).fullScreenIntent)
    }
}
