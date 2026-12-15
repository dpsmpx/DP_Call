// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class MissedHistoryAttentionTest{
    @Test fun negativePersistedCountRestoresZero(){assertEquals(0,MissedCounter.restore(-1).count)}
    @Test fun incrementsWithoutChangingOldSnapshot(){
        val a=MissedCounter.restore(3);val b=a.incremented()
        assertEquals(3,a.count);assertEquals(4,b.count);assertNotSame(a,b)
    }
    @Test fun saturationDoesNotOverflowOrReuseIdentity(){
        val a=MissedCounter.restore(Int.MAX_VALUE);val b=a.incremented()
        assertEquals(Int.MAX_VALUE,b.count);assertNotSame(a,b);assertNull(b.acknowledge(a))
    }
    @Test fun exactPositiveSnapshotClears(){val a=MissedCounter.restore(2);assertEquals(0,a.acknowledge(a)!!.count)}
    @Test fun emptyCounterCannotBeAcknowledged(){val a=MissedCounter.restore(0);assertNull(a.acknowledge(a))}
    @Test fun newerEventCannotBeClearedByStaleButton(){
        val a=MissedCounter.restore(2);assertNull(a.incremented().acknowledge(a))
    }
    @Test fun sameCountAfterResetIsNotSameRevision(){
        val a=MissedCounter.restore(1);val b=a.acknowledge(a)!!.incremented()
        assertEquals(a.count,b.count);assertNull(b.acknowledge(a))
    }
    @Test fun restoredCountHasFreshIdentity(){val a=MissedCounter.restore(1);assertNull(MissedCounter.restore(1).acknowledge(a))}
    @Test fun navigationRequiresRecentReadyForeground(){
        for(tab in listOf(0,1,7))for(ready in listOf(false,true))for(resumed in listOf(false,true))
            assertEquals(tab==1&&ready&&resumed,MissedHistoryAttention.canNavigate(tab,ready,resumed))
    }
    @Test fun acknowledgementAlsoRequiresPositiveCount(){
        for(count in listOf(-1,0,1,Int.MAX_VALUE))for(tab in HomeTab.entries)for(ready in listOf(false,true))for(resumed in listOf(false,true))
            assertEquals(count>0&&tab==HomeTab.RECENT&&ready&&resumed,MissedHistoryAttention.canAcknowledge(tab.id,ready,resumed,count))
    }
    @Test fun defaultAnchor(){assertEquals(6,MissedHistoryAttention.recentFiltersIndex(HomeLayout(),false))}
    @Test fun optionalUpdateAddsOne(){assertEquals(7,MissedHistoryAttention.recentFiltersIndex(HomeLayout(),true))}
    @Test fun directoryFirstOrHiddenToolsAnchor(){assertEquals(3,MissedHistoryAttention.recentFiltersIndex(HomeLayout(blockOrder=HomeBlockOrder.DIRECTORY_CODE_TOOLS),false));assertEquals(3,MissedHistoryAttention.recentFiltersIndex(HomeLayout(showPhoneTools=false,showOwnCode=false),false))}
    @Test fun everyPermutationAndVisibilityMatchesRenderedKeys(){
        for(order in HomeBlockOrder.entries)for(tools in listOf(false,true))for(code in listOf(false,true))for(update in listOf(false,true)){
            val layout=HomeLayout(showPhoneTools=tools,showOwnCode=code,blockOrder=order)
            val keys=mutableListOf("reverse-fallback","status")
            if(update)keys.add("update")
            for(block in order.blocks)when(block){
                HomeBlock.PHONE_TOOLS->if(tools){keys.add("sim-capabilities");keys.add("phone-contacts")}
                HomeBlock.OWN_CODE->if(code)keys.add("own-code")
                HomeBlock.DIRECTORY->{keys.add("protected-history");keys.add(MissedHistoryAttention.FILTERS_KEY)}
            }
            assertEquals(keys.indexOf(MissedHistoryAttention.FILTERS_KEY),MissedHistoryAttention.recentFiltersIndex(layout,update))
        }
    }
}
