// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.Context
import android.net.Uri
import com.dpsmpx.dpcall.archive.RecordingLimits
import com.dpsmpx.dpcall.archive.ArchiveStorageThresholds
import com.dpsmpx.dpcall.archive.AutoAsrPolicy

/** No recordings, passwords or archive metadata in preferences. */
internal class ArchiveSettings(context: Context) {
    private val prefs = context.getSharedPreferences("archive_ui", Context.MODE_PRIVATE)
    var timeoutMinutes: Int
        get() = prefs.getInt("timeout", 15).takeIf { it in OPTIONS } ?: 15
        set(value) { require(value in OPTIONS); prefs.edit().putInt("timeout", value).apply() }
    var recordingMinutes:Int
        get()=RecordingLimits.normalize(prefs.getInt("recording_minutes",RecordingLimits.DEFAULT_MINUTES))
        set(value){RecordingLimits.durationMs(value);prefs.edit().putInt("recording_minutes",value).apply()}
    var storageNotifications:Boolean
        get()=prefs.getBoolean("storage_notifications",false)
        set(value){prefs.edit().putBoolean("storage_notifications",value).apply()}
    var storageThresholds:ArchiveStorageThresholds
        get()=ArchiveStorageThresholds.fromStored(prefs.getInt("archive_warning_mib",1024),prefs.getInt("free_warning_mib",512))
        set(value){prefs.edit().putInt("archive_warning_mib",value.archiveMiB).putInt("free_warning_mib",value.freeMiB).apply()}
    var autoAsr:AutoAsrPolicy
        get()=AutoAsrPolicy(AutoAsrPolicy.Mode.entries.firstOrNull{it.name==prefs.getString("auto_asr_mode",null)}
            ?:AutoAsrPolicy.Mode.MANUAL,prefs.getInt("auto_asr_hour",2).coerceIn(0,23),prefs.getBoolean("auto_asr_charging",true),
            prefs.getInt("auto_asr_min_battery",30).takeIf{it in AutoAsrPolicy.BATTERY_OPTIONS}?:30)
        set(value){prefs.edit().putString("auto_asr_mode",value.mode.name).putInt("auto_asr_hour",value.hour)
            .putBoolean("auto_asr_charging",value.chargingOnly).putInt("auto_asr_min_battery",value.minimumBattery).apply()}
    var autoArchivePeerHistory:Boolean
        get()=prefs.getBoolean("auto_archive_peer_history",false)
        set(value){prefs.edit().putBoolean("auto_archive_peer_history",value).apply()}
    var autoImportOnUnlock:Boolean
        get()=prefs.getBoolean("auto_import_on_unlock",false)
        set(value){prefs.edit().putBoolean("auto_import_on_unlock",value).apply()}
    var folder: Uri?
        get() = prefs.getString("folder", null)?.let(Uri::parse)
        set(value) {
            val edit=prefs.edit().putString("folder",value?.toString())
            if(value!=folder)edit.putBoolean("auto_import_on_unlock",false)
            edit.apply()
        }

    // Persist a bounded delay across process restarts. Wall-clock manipulation is
    // not a cryptographic defense; the password envelope still uses a costly KDF.
    fun passwordAllowed(now: Long = System.currentTimeMillis()): Boolean =
        (prefs.getLong("next_attempt", 0L) - now) !in 1..30_000L

    fun passwordAttempt(now: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("next_attempt", now + 30_000L).commit()
    }
    fun passwordSuccess() { prefs.edit().remove("next_attempt").commit() }
    companion object { val OPTIONS = listOf(1, 5, 15, 30) }
}
