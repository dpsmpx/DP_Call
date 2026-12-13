// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import com.dpsmpx.dpcall.archive.ScreeningDataset
import com.dpsmpx.dpcall.archive.ScreeningDataset.State

/** Atomic current/previous snapshots in private storage, separate from manual rules.
 * Parse and verify on IO only. Corrupt snapshots never contribute to screening. */
internal class ScreeningDatasetStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("screening_dataset_v1", Context.MODE_PRIVATE)

    fun read(): State? = runCatching {
        val all = prefs.all
        fun snapshot(key: String) = if (key in all) {
            val text = all[key] as String
            require(text.length <= ScreeningDataset.MAX_BYTES)
            ScreeningDataset.parse(text.toByteArray(Charsets.UTF_8))
        } else null
        val active = snapshot("active")
        val previous = snapshot("previous")
        val enabled = if ("enabled" in all) all["enabled"] as Boolean else false
        require(!enabled || active != null)
        State(active,previous,enabled)
    }.getOrNull()

    fun update(transform: (State) -> State): State = synchronized(writer) {
        val current = read() ?: throw IllegalStateException("Unreadable dataset")
        val next = transform(current)
        if (next.enabled) check(ScreeningRole.held(app))
        val edit = prefs.edit().putBoolean("enabled",next.enabled)
        val active = next.active
        val previous = next.previous
        if (active == null) edit.remove("active") else edit.putString("active",active.file)
        if (previous == null) edit.remove("previous") else edit.putString("previous",previous.file)
        check(edit.commit())
        next
    }

    /** Explicit removal can recover from corrupt data, but cannot change manual rules. */
    fun remove(): State = synchronized(writer) {
        check(prefs.edit().clear().commit())
        State()
    }
    companion object { private val writer = Any() }
}
