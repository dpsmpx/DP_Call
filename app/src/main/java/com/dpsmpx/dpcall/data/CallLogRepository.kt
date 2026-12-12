package com.dpsmpx.dpcall.data

import android.content.Context
import com.dpsmpx.dpcall.archive.PeerHistoryEntry
import com.dpsmpx.dpcall.archive.PeerHistoryOutcome
import com.dpsmpx.dpcall.archive.RecentPeerHistory
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.callLogDataStore: DataStore<Preferences> by preferencesDataStore(name = "call_log")

enum class CallOutcome { ANSWERED, MISSED, DECLINED, NOT_CONNECTED }

@Serializable
data class CallLogEntry(
    val code: String,
    /** Имя на момент звонка — на случай, если контакт потом удалят. */
    val name: String,
    val incoming: Boolean,
    val outcome: CallOutcome,
    val startedAt: Long,
    val durationSec: Long = 0,
    val journalIds:List<String> = emptyList(),
    val eventId:String?=null
)

internal fun CallLogEntry.toPeerHistory()=PeerHistoryEntry(code,name,incoming,PeerHistoryOutcome.valueOf(outcome.name),startedAt,durationSec,journalIds,eventId)

/** Журнал звонков. Хранится только на устройстве, последние [MAX_ENTRIES] записей. */
class CallLogRepository(context: Context) {
    private val context = context.applicationContext
    private val key = stringPreferencesKey("entries")
    private val json = Json { ignoreUnknownKeys = true }

    val entries: Flow<List<CallLogEntry>> = this.context.callLogDataStore.data.map { decode(it[key]) }

    /** Strict read for the authenticated combined view; corruption is not an empty history. */
    suspend fun snapshot():List<CallLogEntry> = context.callLogDataStore.data.first()[key]?.let{
        json.decodeFromString<List<CallLogEntry>>(it).also{rows->require(rows.size<=MAX_ENTRIES)}
    }?:emptyList()

    private fun decode(raw: String?): List<CallLogEntry> = try {
        raw?.let { json.decodeFromString<List<CallLogEntry>>(it) } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    suspend fun add(entry: CallLogEntry) {
        context.callLogDataStore.edit { prefs ->
            val saved=entry.copy(eventId=entry.eventId?:java.util.UUID.randomUUID().toString())
            // Fail closed on corrupt existing data instead of erasing it on the next call.
            val current=prefs[key]?.let{json.decodeFromString<List<CallLogEntry>>(it)}.orEmpty()
            require(current.size<=MAX_ENTRIES)
            val updated = RecentPeerHistory.append(current,saved)
            prefs[key] = json.encodeToString(updated)
        }
    }

    /** Compare and remove exactly the selected snapshot, in one DataStore edit. */
    suspend fun removeSelected(expected:List<PeerHistoryEntry>,indices:Set<Int>) {
        context.callLogDataStore.edit { prefs ->
            val current=prefs[key]?.let{json.decodeFromString<List<CallLogEntry>>(it)}.orEmpty()
            RecentPeerHistory.remove(current.map{it.toPeerHistory()},expected,indices)
            val kept=current.filterIndexed{index,_->index !in indices}
            if(kept.isEmpty())prefs.remove(key) else prefs[key]=json.encodeToString(kept)
        }
    }

    private companion object {
        const val MAX_ENTRIES = RecentPeerHistory.CAPACITY
    }
}
