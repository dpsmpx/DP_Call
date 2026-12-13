// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class SystemContactEditorPolicyTest {
    private val n="+15550102030"
    private fun uri(parts:List<String>,scheme:String?="content",authority:String?="com.android.contacts",query:Boolean=false)=
        SystemContactEditorPolicy.contactUri(scheme,authority,parts,query)
    @Test fun ordinaryDraftNormalized(){assertEquals(SystemContactEditorPolicy.Draft("Alice",n),
        SystemContactEditorPolicy.draft(" Alice ","+1 (555) 010-2030"))}
    @Test fun emptyNameAllowed(){assertEquals("",SystemContactEditorPolicy.draft("",n)?.name)}
    @Test fun serviceCodeNotExported(){assertNull(SystemContactEditorPolicy.draft("Alice","*100#"))}
    @Test fun malformedNumberNotExported(){for(number in listOf("tel:$n","$n;1","", "1".repeat(81)))assertNull(SystemContactEditorPolicy.draft("Alice",number))}
    @Test fun controlAndBidiNameRejected(){for(name in listOf("A\nB","A\u202EB","A".repeat(257)))assertNull(SystemContactEditorPolicy.draft(name,n))}
    @Test fun numericContactIdAccepted(){assertTrue(uri(listOf("contacts","123")))}
    @Test fun lookupContactAccepted(){assertTrue(uri(listOf("contacts","lookup","key")));assertTrue(uri(listOf("contacts","lookup","key","123")))}
    @Test fun otherSchemesAndAuthoritiesRejected(){
        assertFalse(uri(listOf("contacts","1"),scheme="https"))
        assertFalse(uri(listOf("contacts","1"),authority="evil.example"))
        assertFalse(uri(listOf("contacts","1"),authority="10@com.android.contacts"))
    }
    @Test fun queriesAndFragmentsRejected(){assertFalse(uri(listOf("contacts","1"),query=true))}
    @Test fun dataRawContactsAndPhoneLookupRejected(){
        for(path in listOf(listOf("data","1"),listOf("raw_contacts","1"),listOf("phone_lookup",n),listOf("contacts","1","photo")))
            assertFalse(uri(path))
    }
    @Test fun invalidIdsRejected(){for(id in listOf("0","-1","1.0","99999999999999999999",""))assertFalse(uri(listOf("contacts",id)))}
    @Test fun unsafeLookupRejected(){for(key in listOf("","..",".","a/b","a\\b","a\n","a b"))assertFalse(uri(listOf("contacts","lookup",key)))}
    @Test fun noProviderCollectionOrExtraSegments(){assertFalse(uri(listOf("contacts")));assertFalse(uri(listOf("contacts","lookup","key","1","data")))}
}
