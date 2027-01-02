// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.dpsmpx.dpcall.archive.ManagedCallPhase
import com.dpsmpx.dpcall.archive.ManagedCallSnapshot
import com.dpsmpx.dpcall.archive.PreDialAccountSelection
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30, 35])
class SimSystemIntegrationTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)!!
    private val telecom = app.getSystemService(TelecomManager::class.java)!!
    private val owner = UUID.randomUUID()
    private val number = "2025550142"
    private val incoming = ManagedCallSnapshot(UUID.randomUUID(), ManagedCallPhase.RINGING, number)

    private fun enableNotifications() {
        if (Build.VERSION.SDK_INT >= 33) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
    }

    @Test fun incomingAlertAndOngoingControlsUseSamePrivateCallIdentity() {
        enableNotifications()
        ManagedCallNotifications.publish(app, owner, listOf(incoming))
        val alert = manager.activeNotifications.single().notification
        assertEquals(ManagedCallNotifications.INCOMING, alert.channelId)
        assertEquals(Notification.CATEGORY_CALL, alert.category)
        assertEquals(Notification.VISIBILITY_PRIVATE, alert.visibility)
        val open = shadowOf(alert.contentIntent).savedIntent
        assertEquals(owner.toString(), open.getStringExtra(ManagedCallNotifications.OWNER))
        assertEquals(incoming.id.toString(), open.getStringExtra(ManagedCallNotifications.CALL))
        assertFalse(alert.extras.toString().contains(number))
        assertFalse(open.toUri(0).contains(number))
        if (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()) assertNotNull(alert.fullScreenIntent)
        else assertNull(alert.fullScreenIntent)
        val active = incoming.copy(phase = ManagedCallPhase.ACTIVE)
        ManagedCallNotifications.publish(app, owner, listOf(active))
        val ongoing = manager.activeNotifications.single().notification
        assertEquals(ManagedCallNotifications.ONGOING, ongoing.channelId)
        assertNull(ongoing.fullScreenIntent)
        assertEquals(alert.contentIntent, ongoing.contentIntent)
        ManagedCallNotifications.publish(app, owner, emptyList())
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun waitingCallCanAlertOverOngoingNotificationWithoutRealertingOnUpdates() {
        enableNotifications()
        val active = incoming.copy(id = UUID.randomUUID(), phase = ManagedCallPhase.ACTIVE)
        fun notification() = manager.activeNotifications.single().notification
        ManagedCallNotifications.publish(app, owner, listOf(active))
        val first = notification()
        assertTrue(first.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        ManagedCallNotifications.publish(app, owner, listOf(active, incoming), newRing = true)
        val waiting = notification()
        assertEquals(ManagedCallNotifications.INCOMING, waiting.channelId)
        assertEquals(0, waiting.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        assertNotEquals(first.contentIntent, waiting.contentIntent)
        val open = shadowOf(waiting.contentIntent).savedIntent
        assertEquals(incoming.id.toString(), open.getStringExtra(ManagedCallNotifications.CALL))
        ManagedCallNotifications.publish(app, owner, listOf(active, incoming), newRing = false)
        assertTrue(notification().flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        ManagedCallNotifications.publish(app, owner, listOf(active))
        assertEquals(first.contentIntent, notification().contentIntent)
        assertNull(notification().fullScreenIntent)
    }

    @Test fun blockedNotificationsRemoveStaleCallActions() {
        enableNotifications()
        ManagedCallNotifications.publish(app, owner, listOf(incoming))
        assertEquals(1, manager.activeNotifications.size)
        shadowOf(manager).setNotificationsEnabled(false)
        ManagedCallNotifications.publish(app, owner, listOf(incoming))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    private fun setupAccounts(): List<PhoneAccountHandle> {
        shadowOf(telecom).setDefaultDialerPackage(app.packageName)
        shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE)
        return listOf("SIM A", "SIM B").map { label ->
            val handle = PhoneAccountHandle(ComponentName(app, "TestConnectionService"), label)
            telecom.registerPhoneAccount(PhoneAccount.builder(handle, label)
                .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER or PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION)
                .addSupportedUriScheme(PhoneAccount.SCHEME_TEL).build())
            shadowOf(telecom).enablePhoneAccount(handle, true)
            handle
        }
    }

    @Test fun selectedSimIsPassedToTelecomOnlyOnce() {
        val accounts = setupAccounts()
        val offered = PreDialSimAccounts.read(app, number).map { it.handle }
        assertEquals(accounts.toSet(), offered.toSet())
        val selection = PreDialAccountSelection<PhoneAccountHandle>()
        val token = selection.offer(number, true, offered)[offered.indexOf(accounts.last())].token
        assertTrue(ExperimentalDialer.place(app, number, selection = selection, token = token))
        assertFalse(ExperimentalDialer.place(app, number, selection = selection, token = token))
        assertEquals(accounts.last(), shadowOf(telecom).onlyOutgoingCall.phoneAccount)
    }

    @Test fun removingASimInvalidatesTheEntireOffer() {
        val accounts = setupAccounts()
        val offered = PreDialSimAccounts.read(app, number).map { it.handle }
        val selection = PreDialAccountSelection<PhoneAccountHandle>()
        val token = selection.offer(number, true, offered).last().token
        telecom.unregisterPhoneAccount(accounts.first())
        assertFalse(ExperimentalDialer.place(app, number, selection = selection, token = token))
        assertTrue(shadowOf(telecom).allOutgoingCalls.isEmpty())
    }
}
