// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import android.app.Application
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.data.AppSettings
import com.dpsmpx.dpcall.tor.TorBridges
import com.dpsmpx.dpcall.tor.TorProxy
import com.dpsmpx.dpcall.tor.TorState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class EmbeddedTorTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun loadSettings(): AppSettings = AppSettings::class.java.getDeclaredConstructor(Context::class.java)
        .apply { isAccessible = true }.newInstance(context)

    @Test fun freshInstallHasBridgesButTorIsOff() {
        context.getSharedPreferences("call_settings", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = loadSettings()
        assertFalse(settings.torSignaling.value)
        assertEquals(TorBridges.Mode.BUILTIN, settings.torBridgesMode.value)
        val bridges = context.assets.open("builtin_bridges.txt").bufferedReader().use { TorBridges.parse(it.readText()) }
        assertTrue(TorBridges.transportsOf(bridges).containsAll(listOf("obfs4", "snowflake")))
        assertEquals(TorState.OFF, TorProxy.state.value)
        assertNull(TorProxy.proxy())
    }

    @Test fun implicitLegacyTorSurvivesUpgradeUntilExplicitlyDisabled() {
        context.getSharedPreferences("call_settings", Context.MODE_PRIVATE).edit().clear().commit()
        val torrc = context.getDir("TorService", Context.MODE_PRIVATE).resolve("torrc")
        torrc.writeText("UseBridges 0")
        try {
            val upgraded = loadSettings()
            assertTrue(upgraded.torSignaling.value)
            upgraded.setTorSignaling(false)
            assertFalse(loadSettings().torSignaling.value)
        } finally {
            torrc.delete()
        }
    }

    @Test fun honorsExistingOptOutAndPreservesCustomBridgesAcrossReopen() {
        val bridge = "obfs4 192.0.2.1:443 fixture"
        context.getSharedPreferences("call_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("tor_signaling", false).putString("tor_bridges_mode", "CUSTOM")
            .putString("tor_bridges", bridge).commit()
        val settings = loadSettings()
        assertFalse(settings.torSignaling.value)
        settings.setTorSignaling(true)
        val reopened = loadSettings()
        assertTrue(reopened.torSignaling.value)
        assertEquals(TorBridges.Mode.CUSTOM, reopened.torBridgesMode.value)
        assertEquals(bridge, reopened.torCustomBridges)
    }
}
