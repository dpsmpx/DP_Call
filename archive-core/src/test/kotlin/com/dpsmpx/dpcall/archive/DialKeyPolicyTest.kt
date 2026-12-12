// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class DialKeyPolicyTest{
    private val a=PhoneContactCandidate("A","9001",PhoneContactSource.MANUAL,speedSlot=2)
    private val b=PhoneContactCandidate("B","9002",PhoneContactSource.MANUAL,speedSlot=9)
    private val index=DialContactIndex(listOf(a,b))
    @Test fun normalTapAlwaysAppendsDigitNotShortcut(){
        assertEquals("2",DialKeyPolicy.digit("",'2',true,true))
        assertEquals("123",DialKeyPolicy.digit("12",'3',true,true))
    }
    @Test fun longPressSelectsExactSlot(){
        assertEquals(a,DialKeyPolicy.shortcut(index,index,'2',"",true,true))
        assertEquals(b,DialKeyPolicy.shortcut(index,index,'9',"",true,true))
    }
    @Test fun nonemptyInputNeverOverwritten(){
        for(input in listOf("0","+","*","123"," ")){
            assertNull(DialKeyPolicy.shortcut(index,index,'2',input,true,true))
        }
    }
    @Test fun staleIndexNeverResolvesNewAssignment(){
        val changed=DialContactIndex(listOf(b.copy(speedSlot=2)))
        assertNull(DialKeyPolicy.shortcut(index,changed,'2',"",true,true))
        assertNull(DialKeyPolicy.shortcut(index,DialContactIndex(listOf(a,b)),'2',"",true,true))
    }
    @Test fun missingIndexCannotResolve(){
        assertNull(DialKeyPolicy.shortcut(null,index,'2',"",true,true))
        assertNull(DialKeyPolicy.shortcut(index,null,'2',"",true,true))
    }
    @Test fun backgroundOrPermissionGateBlocksBothActions(){
        for((foreground,editing) in listOf(false to true,true to false,false to false)){
            assertNull(DialKeyPolicy.digit("",'2',foreground,editing))
            assertNull(DialKeyPolicy.shortcut(index,index,'2',"",foreground,editing))
        }
    }
    @Test fun unassignedReservedAndServiceKeysNotShortcuts(){
        for(key in "01345678*#")assertNull(DialKeyPolicy.shortcut(index,index,key,"",true,true))
    }
    @Test fun ambiguousSlotNotSelected(){
        val ambiguous=DialContactIndex(listOf(a,b.copy(speedSlot=2)))
        assertNull(DialKeyPolicy.shortcut(ambiguous,ambiguous,'2',"",true,true))
    }
    @Test fun digitBoundsAndServiceKeyInput(){
        assertNull(DialKeyPolicy.digit("1".repeat(DialInput.MAX_LENGTH),'2',true,true))
        assertNull(DialKeyPolicy.digit("",'A',true,true))
        assertEquals("*",DialKeyPolicy.digit("",'*',true,true))
        assertEquals("*100#",DialKeyPolicy.digit("*100",'#',true,true))
    }
    @Test fun shortcutReturnsPrefillNotServiceCode(){
        val invalid=DialContactIndex(listOf(a.copy(number="*100#")))
        assertNull(DialKeyPolicy.shortcut(invalid,invalid,'2',"",true,true))
        assertEquals(DialInput.Kind.NUMBER,DialInput.parse(DialKeyPolicy.shortcut(index,index,'2',"",true,true)!!.number)?.kind)
    }
}
