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
        for(tab in HomeTab.entries)for(mask in 0..63){
            val x=HomeLayout(tab,mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0,mask and 16!=0,mask and 32!=0)
            assertEquals(x,HomeLayout.decode(x.encode()))
        }
    }
    @Test fun unknownVersionFallsBack(){assertEquals(HomeLayout(),HomeLayout.decode("3:0:0:1:0:0:1:0"))}
    @Test fun v1MigrationPreservesAllOldSettings(){
        val old=HomeLayout(HomeTab.CONTACTS,false,true,false,false)
        assertEquals(old,HomeLayout.decode("1:0:0:1:0:0"))
    }
    @Test fun v1MigrationDefaultsNewNavigation(){val x=HomeLayout.decode("1:1:1:0:1:1");assertTrue(x.bottomNavigation);assertTrue(x.showAddContact)}
    @Test fun v2MigrationRetainsNewOptions(){
        assertEquals(HomeLayout(bottomNavigation=false,showAddContact=false),HomeLayout.decode("2:1:1:0:1:1:0:0"))
    }
    @Test fun encodeUsesVersionThree(){assertTrue(HomeLayout().encode().startsWith("3:"))}
    @Test fun allBlockOrdersCompleteAndDistinct(){
        val orders=HomeBlockOrder.entries
        assertEquals(6,orders.map{it.blocks}.toSet().size)
        for(order in orders)assertEquals(HomeBlock.entries.toSet(),order.blocks.toSet())
    }
    @Test fun blockWireIdsStable(){
        assertEquals((0..5).toList(),HomeBlockOrder.entries.map{it.wireId})
        assertNull(HomeBlockOrder.fromId(6))
    }
    @Test fun moveBlockUp(){
        assertEquals(HomeBlockOrder.CODE_TOOLS_DIRECTORY,HomeLayout().moveBlock(HomeBlock.OWN_CODE,-1).blockOrder)
    }
    @Test fun moveBlockDown(){
        assertEquals(HomeBlockOrder.TOOLS_DIRECTORY_CODE,HomeLayout().moveBlock(HomeBlock.OWN_CODE,1).blockOrder)
    }
    @Test fun movesAtEdgesAndInvalidDeltaDoNothing(){
        val x=HomeLayout()
        assertEquals(x,x.moveBlock(HomeBlock.PHONE_TOOLS,-1))
        assertEquals(x,x.moveBlock(HomeBlock.DIRECTORY,1))
        assertEquals(x,x.moveBlock(HomeBlock.OWN_CODE,2))
    }
    @Test fun adjacentMovesAreReversible(){
        for(order in HomeBlockOrder.entries)for(block in HomeBlock.entries)for(delta in listOf(-1,1)){
            val next=order.moved(block,delta)
            if(next!=order)assertEquals(order,next.moved(block,-delta))
        }
    }
    @Test fun hiddenBlocksNeverHideDirectory(){
        for(order in HomeBlockOrder.entries){
            assertEquals(listOf(HomeBlock.DIRECTORY),HomeLayout(showOwnCode=false,showPhoneTools=false,blockOrder=order).visibleBlocks())
        }
    }
    @Test fun hidingPreservesConfiguredOrder(){
        val x=HomeLayout(blockOrder=HomeBlockOrder.CODE_DIRECTORY_TOOLS)
        assertEquals(listOf(HomeBlock.DIRECTORY,HomeBlock.PHONE_TOOLS),x.copy(showOwnCode=false).visibleBlocks())
        assertEquals(x.blockOrder.blocks,x.visibleBlocks())
    }
    @Test fun v2MigratesAllSettingsAndDefaultOrder(){
        val x=HomeLayout(HomeTab.CONTACTS,false,true,false,false,false,false)
        assertEquals(x,HomeLayout.decode("2:0:0:1:0:0:0:0"))
    }
    @Test fun v3RoundTripsEveryOrderAndOption(){
        for(order in HomeBlockOrder.entries)for(tab in HomeTab.entries)for(mask in 0..63){
            val x=HomeLayout(tab,mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0,mask and 16!=0,mask and 32!=0,order)
            assertEquals(x,HomeLayout.decode(x.encode()))
        }
    }
    @Test fun v3RejectsInvalidOrderAndFlags(){
        for(raw in listOf("3:1:1:0:1:1:1:1:6","3:1:1:0:1:1:1:1:x","3:1:1:0:1:1:2:1:0","3:1:1:0:1:1:1:1","2:1:1:0:1:1:1:1:0"))
            assertEquals(HomeLayout(),HomeLayout.decode(raw))
    }
    @Test fun blockOrderChangeDoesNotChangeOtherSettings(){
        val x=HomeLayout(start=HomeTab.CONTACTS,recentFirst=false,compact=true,showOwnCode=false,bottomNavigation=false,showAddContact=false)
        assertEquals(x.copy(blockOrder=HomeBlockOrder.CODE_TOOLS_DIRECTORY),x.moveBlock(HomeBlock.OWN_CODE,-1))
    }
    @Test fun v2RejectsMixedVersionLengths(){
        for(raw in listOf("1:1:1:0:1:1:0:0","2:1:1:0:1:1"))assertEquals(HomeLayout(),HomeLayout.decode(raw))
    }
    @Test fun v2RejectsInvalidNewFlags(){
        for(raw in listOf("2:0:0:1:0:0:2:0","2:0:0:1:0:0:0:2"))assertEquals(HomeLayout(),HomeLayout.decode(raw))
    }
    @Test fun navigationLocationDoesNotChangeTabIds(){
        val x=HomeLayout(bottomNavigation=false)
        assertEquals(HomeLayout().tabs(),x.tabs());assertEquals(HomeLayout().indexOf(1),x.indexOf(1))
    }
    @Test fun hiddenAddDoesNotHideTabs(){assertEquals(2,HomeLayout(showAddContact=false).tabs().size)}
    @Test fun v1AllCombinationsPreserved(){
        for(tab in HomeTab.entries)for(mask in 0..15){
            val x=HomeLayout(tab,mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0)
            val old=listOf("1",tab.id.toString(),if(x.recentFirst)"1" else "0",if(x.compact)"1" else "0",if(x.showOwnCode)"1" else "0",if(x.showPhoneTools)"1" else "0").joinToString(":")
            assertEquals(x,HomeLayout.decode(old))
        }
    }
    @Test fun v2ResetRestoresNavigationAndAdd(){assertTrue(HomeLayout().bottomNavigation);assertTrue(HomeLayout().showAddContact)}
    @Test fun malformedFallsBack(){
        for(raw in listOf(null,"","1:9:0:1:0:0","1:0:0:1:0:2","1:0:0:1:0","1:0:0:1:0:0:0","x".repeat(10000)))
            assertEquals(HomeLayout(),HomeLayout.decode(raw))
    }
    @Test fun hiddenToolsDoNotHideTabs(){assertEquals(2,HomeLayout(showPhoneTools=false,showOwnCode=false).tabs().size)}
    @Test fun layoutChangesIndependent(){val x=HomeLayout(start=HomeTab.CONTACTS,showOwnCode=false);assertEquals(x.copy(compact=true),HomeLayout.decode(x.copy(compact=true).encode()))}
}
