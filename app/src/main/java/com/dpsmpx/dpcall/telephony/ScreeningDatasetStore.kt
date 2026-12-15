// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import com.dpsmpx.dpcall.archive.ScreeningDataset
import com.dpsmpx.dpcall.archive.ScreeningDataset.State
import com.dpsmpx.dpcall.archive.ScreeningStorageCodec
import java.io.File

/** Atomic current/previous snapshots in private storage, separate from manual rules.
 * Parse and verify on IO only. Corrupt snapshots never contribute to screening. */
internal class ScreeningDatasetStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("screening_dataset_v1", Context.MODE_PRIVATE)

    private val file=AtomicScreeningFile(File(app.noBackupFilesDir,"screening-dataset.v1"),ScreeningStorageCodec.DATASET_LIMIT)

    private fun legacy(): State? = runCatching {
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

    fun read():State? = synchronized(writer){
        runCatching{val bytes=file.read();if(bytes==null)legacy() else ScreeningStorageCodec.decodeDataset(bytes)}.getOrNull()
    }

    fun update(transform: (State) -> State): State = synchronized(writer) {
        val current = read() ?: throw IllegalStateException("Unreadable dataset")
        val next = transform(current)
        if (next.enabled) check(ScreeningRole.held(app))
        file.write(ScreeningStorageCodec.encodeDataset(next))
        next
    }

    /** Explicit removal can recover from corrupt data, but cannot change manual rules. */
    fun remove(): State = synchronized(writer) {
        // Commit an explicit empty state. Deleting the new file would resurrect legacy data.
        val empty=State()
        file.write(ScreeningStorageCodec.encodeDataset(empty))
        // Only erase the old copy after the empty snapshot has been verified.
        // If legacy cleanup fails, report the error; screening still sees the tombstone.
        check(prefs.edit().clear().commit()){"Legacy dataset cleanup failed"}
        empty
    }
    companion object { private val writer = Any() }
}
