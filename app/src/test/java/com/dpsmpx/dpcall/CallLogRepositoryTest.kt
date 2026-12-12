// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.DataStore
import com.dpsmpx.dpcall.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[30])
class CallLogRepositoryTest{
    @get:Rule val folder=TemporaryFolder()
    private val key=stringPreferencesKey("entries")
    private fun entry(at:Long=100)=CallLogEntry("CODE","Name",true,CallOutcome.ANSWERED,at)
    private fun useStore(block:suspend (CallLogRepository,DataStore<Preferences>)->Unit){
        runBlocking{
            val job=SupervisorJob()
            val file=folder.newFolder().resolve("calls.preferences_pb")
            val store=PreferenceDataStoreFactory.create(scope=CoroutineScope(Dispatchers.IO+job)){file}
            try{block(CallLogRepository(store),store)}finally{job.cancelAndJoin()}
        }
    }
    @Test fun emptyIsSuccessfulState(){
        useStore{repo,_->assertEquals(CallLogState.Ready(emptyList()),repo.states.first());assertTrue(repo.snapshot().isEmpty())}
    }
    @Test fun newIdsAndOrderPersist(){
        useStore{repo,_->
            repo.add(entry());repo.add(entry())
            val rows=repo.snapshot()
            assertEquals(2,rows.size)
            assertEquals(2,rows.map{it.eventId}.distinct().size)
            rows.forEach{assertEquals(it.eventId,UUID.fromString(it.eventId!!).toString())}
            assertEquals(CallLogState.Ready(rows),repo.states.first())
        }
    }
    @Test fun legacyRowsRemainReadable(){
        useStore{repo,store->
            store.edit{it[key]="""[{"code":"CODE","name":"Old","incoming":true,"outcome":"ANSWERED","startedAt":1}]"""}
            val old=repo.snapshot().single()
            assertNull(old.eventId)
            repo.add(entry())
            assertEquals(old,repo.snapshot().last())
        }
    }
    @Test fun duplicateExplicitIdIsIdempotentAndConflictRejected(){
        useStore{repo,_->
            val row=entry().copy(eventId=UUID.randomUUID().toString())
            repo.add(row);repo.add(row)
            assertEquals(listOf(row),repo.snapshot())
            try{repo.add(row.copy(name="Changed"));fail("Expected conflict")}catch(_:IllegalArgumentException){}
            assertEquals(listOf(row),repo.snapshot())
        }
    }
    @Test fun corruptedJournalIsUnavailableAndNotOverwritten(){
        useStore{repo,store->
            store.edit{it[key]="invalid json"}
            assertEquals(CallLogState.Unavailable,repo.states.first())
            try{repo.snapshot();fail("Expected decode failure")}catch(_:IllegalArgumentException){}
            try{repo.add(entry());fail("Expected decode failure")}catch(_:IllegalArgumentException){}
            assertEquals("invalid json",store.data.first()[key])
        }
    }
    @Test fun oversizedJournalIsUnavailable(){
        useStore{repo,store->
            val json="""{"code":"CODE","name":"Old","incoming":true,"outcome":"ANSWERED","startedAt":1}"""
            val oversized=List(501){json}.joinToString(",","[","]")
            store.edit{it[key]=oversized}
            assertEquals(CallLogState.Unavailable,repo.states.first())
            try{repo.add(entry());fail("Expected capacity rejection")}catch(_:IllegalArgumentException){}
            assertEquals(oversized,store.data.first()[key])
        }
    }
    @Test fun exactRemovalReturnsCommittedRows(){
        useStore{repo,_->
            repo.add(entry(1));repo.add(entry(2))
            val rows=repo.snapshot()
            val kept=repo.removeSelected(rows.map{it.toPeerHistory()},setOf(0))
            assertEquals(listOf(rows[1]),kept)
            assertEquals(kept,repo.snapshot())
        }
    }
    @Test fun staleSelectionDoesNotRemoveNewCall(){
        useStore{repo,_->
            repo.add(entry(1));val old=repo.snapshot()
            repo.add(entry(2));val current=repo.snapshot()
            try{repo.removeSelected(old.map{it.toPeerHistory()},setOf(0));fail("Expected stale rejection")}catch(_:IllegalArgumentException){}
            assertEquals(current,repo.snapshot())
        }
    }
    @Test fun revocationInsideTransactionPreservesRows(){
        useStore{repo,_->
            repo.add(entry());val rows=repo.snapshot()
            var checks=0
            try{
                repo.removeSelected(rows.map{it.toPeerHistory()},setOf(0)){
                    if(++checks==2)throw SecurityException("Revoked")
                }
                fail("Expected revocation")
            }catch(_:SecurityException){}
            assertEquals(2,checks)
            assertEquals(rows,repo.snapshot())
        }
    }
    @Test fun clearRemovesKeyOnlyAfterExactConfirmation(){
        useStore{repo,store->
            repo.add(entry());val rows=repo.snapshot()
            assertTrue(repo.removeSelected(rows.map{it.toPeerHistory()},rows.indices.toSet()).isEmpty())
            assertNull(store.data.first()[key])
        }
    }
}
