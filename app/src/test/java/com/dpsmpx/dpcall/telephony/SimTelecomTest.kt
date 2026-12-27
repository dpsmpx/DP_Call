// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.telecom.TelecomManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

/** Synthetic Telecom calls only. No device, network or real dial attempts. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SimTelecomTest {
    private val app = RuntimeEnvironment.getApplication()
    private val telecom = shadowOf(app.getSystemService(TelecomManager::class.java)!!)
    // Dial and handoff actions originate from the foreground activity.
    private val activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val number = "+1 (202) 555-0142"

    private fun enableDialer() {
        telecom.setDefaultDialerPackage(app.packageName)
        shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE)
    }

    @Test fun directCallUsesTelecomAndLeavesAccountChoiceToAndroid() {
        enableDialer()
        assertTrue(ExperimentalDialer.place(app, number))
        val record = telecom.onlyOutgoingCall
        assertEquals("tel", record.address.scheme)
        assertEquals("+12025550142", record.address.schemeSpecificPart)
        assertFalse(record.extras.containsKey(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun roleLossAndMissingPermissionBlockDirectCalls() {
        enableDialer()
        telecom.setDefaultDialerPackage("example.phone")
        assertFalse(ExperimentalDialer.place(app, number))
        telecom.setDefaultDialerPackage(app.packageName)
        shadowOf(app).denyPermissions(Manifest.permission.CALL_PHONE)
        assertFalse(ExperimentalDialer.place(app, number))
        assertTrue(telecom.allOutgoingCalls.isEmpty())
    }

    @Test fun serviceCodeNeedsExactConfirmationAndIsEncoded() {
        enableDialer()
        assertFalse(ExperimentalDialer.place(app, "*123#"))
        assertFalse(ExperimentalDialer.place(app, "*123#", "*124#"))
        assertTrue(ExperimentalDialer.place(app, "*123#", "*123#"))
        assertEquals("*123#", telecom.onlyOutgoingCall.address.schemeSpecificPart)
        assertNull(telecom.onlyOutgoingCall.address.fragment)
    }

    @Test fun staleSimTokenCannotFallBackToDefault() {
        enableDialer()
        assertFalse(ExperimentalDialer.place(app, number, token = UUID.randomUUID()))
        assertTrue(telecom.allOutgoingCalls.isEmpty())
    }

    @Test fun openingKeypadNeverDispatchesOrRecurses() {
        enableDialer()
        assertTrue(SystemDialer.open(activity, number))
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL, intent.action)
        assertEquals(DialEntryActivity::class.java.name, intent.component?.className)
        assertFalse(SystemDialer.handoff(activity, number))
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(telecom.allOutgoingCalls.isEmpty())
    }

    @Test fun companionCanOnlyOpenCurrentExternalPhoneApp() {
        telecom.setDefaultDialerPackage("example.phone")
        assertTrue(SystemDialer.handoff(activity, number))
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL, intent.action)
        assertEquals("example.phone", intent.`package`)
        assertTrue(telecom.allOutgoingCalls.isEmpty())
    }

    @Test fun callScreenIsScopedAndHasNoPhoneNumber() {
        val owner = UUID.randomUUID()
        val id = UUID.randomUUID()
        val intent = ManagedCallNotifications.screenIntent(app, owner, id, true)
        assertEquals(ManagedCallsActivity::class.java.name, intent.component?.className)
        assertEquals(owner.toString(), intent.getStringExtra(ManagedCallNotifications.OWNER))
        assertEquals(id.toString(), intent.getStringExtra(ManagedCallNotifications.CALL))
        assertTrue(intent.getBooleanExtra(ManagedCallNotifications.SHOW_KEYPAD, false))
        assertEquals("dpcall-managed://screen/$owner/$id", intent.dataString)
    }
}
