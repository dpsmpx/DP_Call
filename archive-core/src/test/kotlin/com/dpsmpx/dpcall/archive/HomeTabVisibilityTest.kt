// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class HomeTabVisibilityTest{
    @Test fun defaultBothVisible(){assertEquals(HomeLayout().tabs(),HomeLayout().visibleTabs());assertTrue(HomeLayout().hiddenTabs().isEmpty())}
    @Test fun recentHidden(){val x=HomeLayout(showRecentTab=false);assertEquals(listOf(HomeTab.CONTACTS),x.visibleTabs());assertEquals(listOf(HomeTab.RECENT),x.hiddenTabs())}
    @Test fun contactsHidden(){val x=HomeLayout(showContactsTab=false);assertEquals(listOf(HomeTab.RECENT),x.visibleTabs());assertEquals(listOf(HomeTab.CONTACTS),x.hiddenTabs())}
    @Test fun bothHiddenStillReachable(){val x=HomeLayout(showRecentTab=false,showContactsTab=false);assertTrue(x.visibleTabs().isEmpty());assertEquals(x.tabs(),x.hiddenTabs())}
    @Test fun orderRetainedInMenu(){val x=HomeLayout(recentFirst=false,showRecentTab=false,showContactsTab=false);assertEquals(listOf(HomeTab.CONTACTS,HomeTab.RECENT),x.hiddenTabs())}
    @Test fun independentStartupEvenWhenHidden(){
        for(tab in HomeTab.entries){val x=HomeLayout(start=tab).setTabVisible(tab,false);assertEquals(tab,x.start);assertTrue(tab in x.hiddenTabs())}
    }
    @Test fun semanticIdsAndIndicesUnchanged(){
        for(tab in HomeTab.entries){val x=HomeLayout().setTabVisible(tab,false);assertEquals(HomeLayout().indexOf(tab.id),x.indexOf(tab.id));assertEquals(tab,HomeTab.fromId(tab.id))}
    }
    @Test fun notificationStillNavigatesToHiddenRecent(){
        val x=HomeLayout(showRecentTab=false)
        assertTrue(MissedHistoryAttention.canNavigate(HomeTab.RECENT.id,true,true))
        assertEquals(MissedHistoryAttention.recentFiltersIndex(HomeLayout(),true),MissedHistoryAttention.recentFiltersIndex(x,true))
    }
    @Test fun visibilityChangesOnlyTarget(){val x=HomeLayout(start=HomeTab.CONTACTS,compact=true,showOwnCode=false);assertEquals(x.copy(showRecentTab=false),x.setTabVisible(HomeTab.RECENT,false));assertEquals(x,x.setTabVisible(HomeTab.RECENT,false).setTabVisible(HomeTab.RECENT,true))}
    @Test fun everyVisibilityPartitionsSemanticTabs(){
        for(first in listOf(false,true))for(recent in listOf(false,true))for(contacts in listOf(false,true)){
            val x=HomeLayout(recentFirst=first,showRecentTab=recent,showContactsTab=contacts)
            assertEquals(x.tabs().toSet(),(x.visibleTabs()+x.hiddenTabs()).toSet())
            assertTrue(x.visibleTabs().intersect(x.hiddenTabs().toSet()).isEmpty())
            assertEquals(2,x.visibleTabs().size+x.hiddenTabs().size)
        }
    }
    @Test fun v3MigrationPreservesFlagsAndOrder(){
        val x=HomeLayout(HomeTab.CONTACTS,false,true,false,false,false,false,HomeBlockOrder.DIRECTORY_CODE_TOOLS)
        assertEquals(x,HomeLayout.decode("3:0:0:1:0:0:0:0:5"))
    }
    @Test fun v1AndV2DefaultVisibility(){
        for(raw in listOf("1:0:0:1:0:0","2:0:0:1:0:0:0:0")){
            val x=HomeLayout.decode(raw);assertTrue(x.showRecentTab);assertTrue(x.showContactsTab)
        }
    }
    @Test fun v4RejectsMalformedVisibilityAndOrder(){
        for(raw in listOf("4:1:1:0:1:1:1:1:0:2:1","4:1:1:0:1:1:1:1:0:1:x","4:1:1:0:1:1:1:1:6:1:1","4:1:1:0:1:1:1:1:0:1","3:1:1:0:1:1:1:1:0:1:1"))
            assertEquals(HomeLayout(),HomeLayout.decode(raw))
    }
    @Test fun v4All3072ConfigurationsRoundTrip(){
        for(order in HomeBlockOrder.entries)for(tab in HomeTab.entries)for(mask in 0..255){
            val x=HomeLayout(tab,mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0,
                mask and 16!=0,mask and 32!=0,order,mask and 64!=0,mask and 128!=0)
            assertEquals(x,HomeLayout.decode(x.encode()))
        }
    }
}
