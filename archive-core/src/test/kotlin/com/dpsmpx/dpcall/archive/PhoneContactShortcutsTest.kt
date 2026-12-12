// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class PhoneContactShortcutsTest{
    private val a=PhoneContactCandidate("A","9001",PhoneContactSource.MANUAL)
    private val b=PhoneContactCandidate("B","9002",PhoneContactSource.MANUAL)
    @Test fun explicitFavoriteAndSlot(){
        val updated=PhoneContactShortcuts.update(listOf(a,b),a,true,2)
        assertEquals(a.copy(favorite=true,speedSlot=2),updated.first())
        assertEquals(b,updated.last())
    }
    @Test fun reservedAndOutOfRangeSlotsRejected(){
        for(slot in listOf(-1,0,1,10))assertThrows(IllegalArgumentException::class.java){
            PhoneContactShortcuts.update(listOf(a),a,false,slot)
        }
    }
    @Test fun occupiedSlotCannotBeSilentlyReassigned(){
        val occupied=a.copy(speedSlot=5)
        assertThrows(IllegalArgumentException::class.java){
            PhoneContactShortcuts.update(listOf(occupied,b),b,true,5)
        }
    }
    @Test fun explicitClearThenReassign(){
        val occupied=a.copy(favorite=true,speedSlot=5)
        val cleared=PhoneContactShortcuts.update(listOf(occupied,b),occupied,true,null)
        assertTrue(cleared.first().favorite)
        assertEquals(b.copy(speedSlot=5),PhoneContactShortcuts.update(cleared,b,false,5).last())
    }
    @Test fun staleContactRejected(){
        assertThrows(IllegalArgumentException::class.java){
            PhoneContactShortcuts.update(listOf(a.copy(name="Changed")),a,true,2)
        }
        assertThrows(IllegalArgumentException::class.java){PhoneContactShortcuts.update(emptyList(),a,true,2)}
    }
    @Test fun numberChangeClearsShortcutsButRenamePreserves(){
        val old=a.copy(favorite=true,speedSlot=3)
        assertEquals(old.copy(name="Renamed"),PhoneContactImport.edit(listOf(old),old.number,"Renamed",old.number).single())
        assertEquals(b.copy(name="A"),PhoneContactImport.edit(listOf(old),old.number,"A",b.number).single())
    }
    @Test fun importNeverAssignsAndExistingSettingsWin(){
        val old=a.copy(favorite=true,speedSlot=3)
        assertEquals(listOf(old,b),PhoneContactImport.merge(listOf(old),listOf(a,b.copy(favorite=true,speedSlot=4))))
    }
    @Test fun deleteFreesSlotWithoutRetargeting(){
        val old=a.copy(speedSlot=2)
        assertTrue(PhoneContactShortcuts.assigned(PhoneContactImport.remove(listOf(old,b),a.number)).isEmpty())
    }
    @Test fun ambiguousSlotsAndServiceCodesNotActionable(){
        assertTrue(PhoneContactShortcuts.assigned(listOf(a.copy(speedSlot=2),b.copy(speedSlot=2))).isEmpty())
        assertTrue(PhoneContactShortcuts.assigned(listOf(a.copy(number="*100#",speedSlot=3))).isEmpty())
    }
    @Test fun favoritesPrioritizedOnlyInsideSameMatchRank(){
        val index=DialContactIndex(listOf(a.copy(name="Alice"),b.copy(name="Alice",favorite=true),a.copy(number="254")))
        assertEquals(listOf("254","9002","9001"),index.search("254").map{it.number})
    }
    @Test fun favoritesBoundedAndSlotsSorted(){
        val rows=(2..9).map{a.copy(number="900${it}",favorite=true,speedSlot=10-it+1)}
        val index=DialContactIndex(rows)
        assertEquals(6,index.favorites.size)
        assertEquals((2..9).toList(),index.shortcuts.map{it.speedSlot})
    }
}
