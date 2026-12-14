// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.ContentResolver
import android.os.Build
import android.provider.ContactsContract
import android.provider.SimPhonebookContract
import androidx.annotation.RequiresApi
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhoneContactImport
import com.dpsmpx.dpcall.archive.PhoneContactSource
import java.io.IOException

internal data class ContactScan(val contacts:List<PhoneContactCandidate>,val simUnavailable:Boolean,
    val accountsUnavailable:Boolean=false,val requiresPermission:Boolean=true){
    // Process-local identity; never persists a selection across provider scans.
    val selectionIdentity=Any()
}

internal class PhoneContactSources(private val resolver:ContentResolver) {
    fun scan(cancel:()->Unit):ContactScan {
        val rows=LinkedHashMap<String,PhoneContactCandidate>()
        fun add(row:PhoneContactCandidate){
            PhoneContactImport.normalize(row)?.let {
                // Keep source distinctions in preview; persistence deduplicates by number.
                rows.putIfAbsent("${it.source}:${it.simSlot}:${it.number}",it)
                if(rows.size>PhoneContactImport.MAX_CONTACTS)throw IllegalStateException("Contact scan capacity exceeded")
            }
        }
        val raw=HashMap<Long,PhoneContactSource>()
        val groups=HashMap<Long,String>()
        val accountsUnavailable=try{
            resolver.query(ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID,ContactsContract.RawContacts.ACCOUNT_TYPE),
                "${ContactsContract.RawContacts.DELETED}=0",null,null)?.use{c->
                while(c.moveToNext()){
                    cancel()
                    if(raw.size>=100_000)throw IllegalStateException("Contact account capacity exceeded")
                    raw[c.getLong(0)]=PhoneContactImport.source(c.getString(1))
                }
                false
            }?:true
        }catch(e:SecurityException){raw.clear();true}
         catch(e:IllegalArgumentException){raw.clear();true}
        resolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID),
            null,null,"${ContactsContract.CommonDataKinds.Phone._ID} ASC")?.use{c->
            while(c.moveToNext()){
                cancel()
                add(PhoneContactCandidate(c.getString(0).orEmpty(),c.getString(1).orEmpty(),
                    raw[c.getLong(2)]?:PhoneContactSource.UNKNOWN,groupId=groups.getOrPut(c.getLong(2)){java.util.UUID.randomUUID().toString()}))
            }
        }?:throw IOException("Contacts provider unavailable")
        var unavailable=Build.VERSION.SDK_INT<31
        if(Build.VERSION.SDK_INT>=31){
            unavailable=try{scanSim(cancel,::add);false}
            catch(e:java.util.concurrent.CancellationException){throw e}
            catch(e:SecurityException){true}
            catch(e:IllegalArgumentException){true}
            catch(e:IOException){true}
        }
        return ContactScan(rows.values.toList(),unavailable,accountsUnavailable)
    }

    @RequiresApi(31)
    private fun scanSim(cancel:()->Unit,add:(PhoneContactCandidate)->Unit){
        val subscriptions=LinkedHashMap<Int,Int>()
        resolver.query(SimPhonebookContract.ElementaryFiles.CONTENT_URI,
            arrayOf(SimPhonebookContract.ElementaryFiles.SUBSCRIPTION_ID,
                SimPhonebookContract.ElementaryFiles.SLOT_INDEX,
                SimPhonebookContract.ElementaryFiles.EF_TYPE),null,null,null)?.use{c->
            while(c.moveToNext()){
                cancel()
                if(c.getInt(2)==SimPhonebookContract.ElementaryFiles.EF_ADN)
                    subscriptions[c.getInt(0)]=c.getInt(1)
            }
        }?:throw IOException("SIM phonebook unavailable")
        var failed=false
        for((sub,slot) in subscriptions){
            cancel()
            try {
                resolver.query(SimPhonebookContract.SimRecords.getContentUri(sub,SimPhonebookContract.ElementaryFiles.EF_ADN),
                    arrayOf(SimPhonebookContract.SimRecords.NAME,SimPhonebookContract.SimRecords.PHONE_NUMBER),
                    null,null,null)?.use{c->
                    while(c.moveToNext()){
                        cancel()
                        add(PhoneContactCandidate(c.getString(0).orEmpty(),c.getString(1).orEmpty(),PhoneContactSource.SIM,slot))
                    }
                }?:run{failed=true}
            }catch(e:IllegalArgumentException){failed=true}
            catch(e:SecurityException){failed=true}
        }
        if(failed)throw IOException("Some SIM phonebooks unavailable")
    }
}
