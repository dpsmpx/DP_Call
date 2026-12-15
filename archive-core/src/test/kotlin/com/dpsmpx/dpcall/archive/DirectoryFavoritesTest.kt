// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class DirectoryFavoritesTest{
    private val a=DirectoryPeer(PhonePeerLink("A".repeat(52),1),"A")
    private val b=DirectoryPeer(PhonePeerLink("B".repeat(52),2),"B",true)
    private val c=DirectoryPeer(PhonePeerLink("C".repeat(52),3),"C",true)
    private val phone=PhoneContactCandidate("A","9001",PhoneContactSource.MANUAL,peerLink=a.identity)
    private val marked=phone.copy(number="9002",favorite=true)
    private val plainGroup=PhoneContactImport.Group("plain",listOf(phone))
    private val starredGroup=PhoneContactImport.Group("starred",listOf(phone,marked))
    @Test fun exactPeerIndex(){assertEquals(1,DirectoryFavorites.exactPeerIndex(listOf(a,b),b))}
    @Test fun missingPeerRejected(){assertThrows(IllegalArgumentException::class.java){DirectoryFavorites.exactPeerIndex(listOf(a),b)}}
    @Test fun recreatedPeerRejected(){assertThrows(IllegalArgumentException::class.java){DirectoryFavorites.exactPeerIndex(listOf(a.copy(identity=a.identity.copy(createdAt=2))),a)}}
    @Test fun renamedPeerRejected(){assertThrows(IllegalArgumentException::class.java){DirectoryFavorites.exactPeerIndex(listOf(a.copy(name="Changed")),a)}}
    @Test fun staleFavoriteRejected(){assertThrows(IllegalArgumentException::class.java){DirectoryFavorites.exactPeerIndex(listOf(a.copy(favorite=true)),a)}}
    @Test fun ambiguousCaseVariantRejected(){assertThrows(IllegalArgumentException::class.java){DirectoryFavorites.exactPeerIndex(listOf(a,a.copy(identity=a.identity.copy(code=a.identity.code.lowercase()))),a)}}
    @Test fun oldPeerDefaultFalse(){assertFalse(a.favorite)}
    @Test fun favoritePeersFirstAndStable(){assertEquals(listOf(b,c,a),DirectoryFavorites.peers(listOf(a,b,c),false))}
    @Test fun favoritePeersOnly(){assertEquals(listOf(b,c),DirectoryFavorites.peers(listOf(a,b,c),true))}
    @Test fun groupFavoritePreservesWholeGroup(){assertEquals(listOf(starredGroup),DirectoryFavorites.groups(listOf(plainGroup,starredGroup),true));assertEquals(listOf(phone,marked),starredGroup.rows)}
    @Test fun groupFavoriteFirst(){assertEquals(listOf(starredGroup,plainGroup),DirectoryFavorites.groups(listOf(plainGroup,starredGroup),false))}
    @Test fun combinedPeerFavoriteDoesNotNeedFavoriteNumber(){
        val item=PhonePeerAssociation.Combined(b,listOf(phone.copy(peerLink=b.identity)))
        assertEquals(listOf(item),DirectoryFavorites.combined(listOf(item),true))
    }
    @Test fun combinedFavoriteNumberPreservesAllNumbers(){
        val item=PhonePeerAssociation.Combined(a,listOf(phone,marked))
        assertEquals(listOf(item),DirectoryFavorites.combined(listOf(item),true))
    }
    @Test fun projectionRespectsSearchAndSeparateDomains(){
        val projection=PhonePeerAssociation.project(listOf(a,b,c),listOf(phone,marked),"9001")
        val filtered=DirectoryFavorites.project(projection,true)
        assertEquals(listOf(phone,marked),filtered.combined.single().rows)
        assertTrue(filtered.peers.isEmpty());assertTrue(filtered.phones.isEmpty())
        assertTrue(DirectoryFavorites.peers(listOf(a),true).isEmpty())
    }
}
