// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class HomeLayoutTest{
    @Test fun classicDefault(){assertEquals(HomeTab.RECENT,HomeLayout().start);assertTrue(HomeLayout().recentFirst)}
    @Test fun defaultBothTabs(){assertEquals(listOf(HomeTab.RECENT,HomeTab.CONTACTS),HomeLayout().tabs())}
    @Test fun reorderBothTabs(){assertEquals(listOf(HomeTab.CONTACTS,HomeTab.RECENT),HomeLayout(recentFirst=false).tabs())}
    @Test fun recentSemanticIdStable(){assertEquals(1,HomeTab.RECENT.id);assertEquals(0,HomeTab.CONTACTS.id)}
    @Test fun recentIndexFollowsOrder(){assertEquals(0,HomeLayout().indexOf(1));assertEquals(1,HomeLayout(recentFirst=false).indexOf(1))}
    @Test fun contactsIndexFollowsOrder(){assertEquals(1,HomeLayout().indexOf(0));assertEquals(0,HomeLayout(recentFirst=false).indexOf(0))}
    @Test fun invalidTabSafe(){assertNull(HomeTab.fromId(9));assertEquals(0,HomeLayout().indexOf(9))}
    @Test fun startupIndependentFromOrder(){val x=HomeLayout(start=HomeTab.CONTACTS);assertEquals(HomeTab.RECENT,x.tabs().first());assertEquals(HomeTab.CONTACTS,x.start)}
    @Test fun defaultRoundTrip(){assertEquals(HomeLayout(),HomeLayout.decode(HomeLayout().encode()))}
    @Test fun allConfigurationCombinationsRoundTrip(){
        for(tab in HomeTab.entries)for(mask in 0..15){
            val x=HomeLayout(tab,mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0)
            assertEquals(x,HomeLayout.decode(x.encode()))
        }
    }
    @Test fun unknownVersionFallsBack(){assertEquals(HomeLayout(),HomeLayout.decode("2:0:0:1:0:0"))}
    @Test fun malformedFallsBack(){
        for(raw in listOf(null,"","1:9:0:1:0:0","1:0:0:1:0:2","1:0:0:1:0","1:0:0:1:0:0:0","x".repeat(10000)))
            assertEquals(HomeLayout(),HomeLayout.decode(raw))
    }
    @Test fun hiddenToolsDoNotHideTabs(){assertEquals(2,HomeLayout(showPhoneTools=false,showOwnCode=false).tabs().size)}
    @Test fun layoutChangesIndependent(){val x=HomeLayout(start=HomeTab.CONTACTS,showOwnCode=false);assertEquals(x.copy(compact=true),HomeLayout.decode(x.copy(compact=true).encode()))}
}
