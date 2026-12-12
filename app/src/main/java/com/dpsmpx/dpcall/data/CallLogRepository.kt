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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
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

/** Loading and unavailable are never represented as a successful empty journal. */
sealed interface CallLogState{
    object Loading:CallLogState
    data class Ready(val rows:List<CallLogEntry>):CallLogState
    object Unavailable:CallLogState
}

/** Device-local recent journal. The injected DataStore constructor supports isolated integration tests. */
class CallLogRepository internal constructor(private val dataStore:DataStore<Preferences>) {
    constructor(context:Context):this(context.applicationContext.callLogDataStore)
    private val key=stringPreferencesKey("entries")
    private val json=Json{ignoreUnknownKeys=true}

    val states:Flow<CallLogState> = dataStore.data.map<Preferences,CallLogState>{prefs->
        try{CallLogState.Ready(decodeStrict(prefs[key]))}
        catch(e:CancellationException){throw e}
        catch(_:Exception){CallLogState.Unavailable}
    }.catch{error->
        if(error is CancellationException)throw error
        emit(CallLogState.Unavailable)
    }

    /** Strict read for the authenticated combined view; corruption is not an empty history. */
    suspend fun snapshot():List<CallLogEntry> = decodeStrict(dataStore.data.first()[key])

    private fun decodeStrict(raw:String?):List<CallLogEntry>{
        if(raw==null)return emptyList()
        require(raw.length<=MAX_JSON_CHARS){"Recent history size limit"}
        return json.decodeFromString<List<CallLogEntry>>(raw).also{rows->require(rows.size<=MAX_ENTRIES)}
    }
    private fun encode(rows:List<CallLogEntry>):String=json.encodeToString(rows).also{
        require(it.length<=MAX_JSON_CHARS){"Recent history size limit"}
    }

    suspend fun add(entry:CallLogEntry){
        dataStore.edit{prefs->
            val current=decodeStrict(prefs[key])
            val saved=entry.copy(eventId=entry.eventId?:java.util.UUID.randomUUID().toString())
            // Never replace an existing event with a different payload.
            val same=current.filter{it.eventId==saved.eventId}
            if(same.isNotEmpty()){
                require(same.size==1&&same.single()==saved){"Conflicting recent event ID"}
                return@edit
            }
            prefs[key]=encode(RecentPeerHistory.append(current,saved))
        }
    }

    /** Compare and remove exactly the selected snapshot in one edit. The caller
     * can recheck authorization immediately before mutation inside that edit.
     * Return the committed snapshot rather than reading a second revision. */
    suspend fun removeSelected(expected:List<PeerHistoryEntry>,indices:Set<Int>,guard:()->Unit={}):List<CallLogEntry>{
        val committed=dataStore.edit{prefs->
            guard()
            val current=decodeStrict(prefs[key])
            RecentPeerHistory.remove(current.map{it.toPeerHistory()},expected,indices)
            val kept=current.filterIndexed{index,_->index !in indices}
            val encoded=if(kept.isEmpty())null else encode(kept)
            guard()
            if(encoded==null)prefs.remove(key)else prefs[key]=encoded
        }
        return decodeStrict(committed[key])
    }

    private companion object{
        const val MAX_ENTRIES=RecentPeerHistory.CAPACITY
        const val MAX_JSON_CHARS=8*1024*1024
    }
}
