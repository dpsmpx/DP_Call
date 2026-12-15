// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhoneContactImport
import com.dpsmpx.dpcall.archive.PhoneContactTransactions
import com.dpsmpx.dpcall.archive.PhoneContactGrouping
import com.dpsmpx.dpcall.archive.PhoneContactSource
import com.dpsmpx.dpcall.archive.PhoneContactShortcuts
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.archive.PhonePeerAssociation
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.util.CodeValidator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.phoneContactsDataStore by preferencesDataStore("phone_contacts")
/** Separate from P2P identity contacts; corrupt data aborts writes rather than overwriting. */
internal class PhoneContactsRepository(context:Context){
    private val store=context.applicationContext.phoneContactsDataStore
    private val key=stringPreferencesKey("rows")
    private val peers=ContactsRepository(context.applicationContext)
    @Serializable private data class Link(val code:String,val createdAt:Long)
    @Serializable private data class Row(val name:String,val number:String,val source:String,val simSlot:Int?=null,val groupId:String?=null,val favorite:Boolean=false,val speedSlot:Int?=null,val peerLink:Link?=null)
    private fun decode(raw:String?):List<PhoneContactCandidate> =
        raw?.let{Json.decodeFromString<List<Row>>(it).map{r->
            PhoneContactCandidate(r.name,r.number,PhoneContactSource.valueOf(r.source),r.simSlot,r.groupId,r.favorite,r.speedSlot,r.peerLink?.let{PhonePeerLink(it.code,it.createdAt)})
        }}?:emptyList()
    private fun encode(rows:List<PhoneContactCandidate>)=
        Json.encodeToString(rows.map{Row(it.name,it.number,it.source.name,it.simSlot,it.groupId,it.favorite,it.speedSlot,it.peerLink?.let{link->Link(link.code,link.createdAt)})})
    // Read errors are visible; do not convert damaged storage into an empty directory.
    val directory = store.data.map { prefs -> Result.success(decode(prefs[key])) }
        .catch { error -> if(error is CancellationException)throw error else emit(Result.failure(error)) }
    suspend fun list()=decode(store.data.first()[key])
    suspend fun editExpected(expected:PhoneContactCandidate?,name:String,number:String){
        store.edit{prefs->prefs[key]=encode(PhoneContactTransactions.edit(decode(prefs[key]),expected,name,number))}
    }
    suspend fun appendExpected(expected:PhoneContactCandidate,number:String){
        store.edit{prefs->prefs[key]=encode(PhoneContactTransactions.append(decode(prefs[key]),expected,number))}
    }
    suspend fun changeGroup(plan:PhoneContactGrouping.Plan){
        store.edit{prefs->prefs[key]=encode(PhoneContactGrouping.apply(decode(prefs[key]),plan))}
    }
    suspend fun removeExpected(expected:PhoneContactCandidate){
        store.edit{prefs->prefs[key]=encode(PhoneContactTransactions.remove(decode(prefs[key]),expected))}
    }
    suspend fun importConfirmed(plan:PhoneContactTransactions.ImportPlan):Int{
        store.edit{prefs->prefs[key]=encode(PhoneContactTransactions.apply(decode(prefs[key]),plan))}
        return plan.added
    }
    suspend fun edit(oldNumber:String?,name:String,number:String){
        store.edit{prefs->prefs[key]=encode(PhoneContactImport.edit(decode(prefs[key]),oldNumber,name,number))}
    }
    suspend fun addNumber(anchor:String,number:String){
        store.edit{prefs->prefs[key]=encode(PhoneContactImport.addNumber(decode(prefs[key]),anchor,number))}
    }
    suspend fun updateShortcut(expected:PhoneContactCandidate,favorite:Boolean,slot:Int?){
        store.edit{prefs->
            prefs[key]=encode(PhoneContactShortcuts.update(decode(prefs[key]),expected,favorite,slot))
        }
    }
    suspend fun updatePeerLink(expected:PhoneContactCandidate,target:PhonePeerLink?){
        val available=if(target==null)emptySet() else peers.getAll()
            .filter{CodeValidator.isValid(it.code)}
            .map{PhonePeerLink(it.code,it.createdAt)}.groupingBy{it}.eachCount()
            .filterValues{it==1}.keys
        store.edit{prefs->
            prefs[key]=encode(PhonePeerAssociation.update(decode(prefs[key]),expected,target,available))
        }
    }
    suspend fun remove(number:String){
        store.edit{prefs->prefs[key]=encode(PhoneContactImport.remove(decode(prefs[key]),number))}
    }
    suspend fun import(rows:List<PhoneContactCandidate>):Int{
        var added=0
        store.edit{prefs->
            val old=decode(prefs[key])
            val next=PhoneContactImport.merge(old,rows)
            added=next.size-old.size
            prefs[key]=encode(next)
        }
        return added
    }
}
