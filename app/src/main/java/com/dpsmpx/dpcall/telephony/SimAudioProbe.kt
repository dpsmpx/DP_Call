// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.archive.SimAudioCapabilities

/** Query capabilities only. No AudioRecord, effect instances, call audio
 * capture, global mode changes, hidden APIs or system settings mutations. */
internal object SimAudioProbe {
    fun read(context:Context):SimAudioCapabilities{
        val telephony=context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val isDefault=runCatching{
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage==context.packageName
        }.getOrDefault(false)
        val permission=ContextCompat.checkSelfPermission(context,"android.permission.CAPTURE_AUDIO_OUTPUT")==PackageManager.PERMISSION_GRANTED
        return SimAudioCapabilities(telephony,isDefault,permission,
            runCatching{AcousticEchoCanceler.isAvailable()}.getOrNull(),
            runCatching{NoiseSuppressor.isAvailable()}.getOrNull(),
            runCatching{AutomaticGainControl.isAvailable()}.getOrNull())
    }
}
