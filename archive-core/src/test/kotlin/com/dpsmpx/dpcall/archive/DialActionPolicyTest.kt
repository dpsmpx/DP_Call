// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.DialActionPolicy.Action

class DialActionPolicyTest{
    @Test fun ordinaryHandoffAndBusy(){
        assertEquals(Action.HANDOFF,DialActionPolicy.action("123",null,false,false,true,false,false))
        assertEquals(Action.BLOCKED,DialActionPolicy.action("123",null,false,false,false,false,false))
    }
    @Test fun changedRoleCannotChangeAction(){
        assertEquals(Action.BLOCKED,DialActionPolicy.action("123",null,false,true,true,true,false))
        assertEquals(Action.BLOCKED,DialActionPolicy.action("123",null,true,false,true,true,false))
    }
    @Test fun serviceConfirmationIsExact(){
        assertEquals(Action.BLOCKED,DialActionPolicy.action("*101#","*100#",true,true,true,true,false))
        assertEquals(Action.PLACE,DialActionPolicy.action("*100#","*100#",true,true,true,true,false))
        assertEquals(Action.BLOCKED,DialActionPolicy.action("*100#",null,false,false,true,true,false))
    }
    @Test fun permissionNeverImplicitlyPlacesCall(){
        assertEquals(Action.REQUEST_PERMISSION,DialActionPolicy.action("123",null,true,true,true,false,false))
        assertEquals(Action.BLOCKED,DialActionPolicy.action("123",null,true,true,true,true,true))
        assertEquals(Action.PLACE,DialActionPolicy.action("123",null,true,true,true,true,false))
    }
    @Test fun overlongAndMalformedCannotDispatch(){
        assertEquals(Action.BLOCKED,DialActionPolicy.action(" ".repeat(78)+"123",null,true,true,true,true,false))
        assertEquals(Action.BLOCKED,DialActionPolicy.action("123;4",null,true,true,true,true,false))
    }
    @Test fun backgroundOrLockedCannotDispatchAnyAction(){
        for(managed in listOf(false,true))for(granted in listOf(false,true)){
            assertEquals(Action.BLOCKED,DialActionPolicy.action("123",null,managed,managed,true,granted,false,foreground=false))
        }
    }
    @Test fun successfulDispatchCannotRepeat(){
        for(managed in listOf(false,true)){
            assertEquals(Action.BLOCKED,DialActionPolicy.action("123",null,managed,managed,true,true,false,dispatched=true))
        }
    }
    @Test fun serviceCodeMustBeReconfirmedAfterPermission(){
        assertEquals(Action.REQUEST_PERMISSION,DialActionPolicy.action("*100#","*100#",true,true,true,false,false))
        assertEquals(Action.BLOCKED,DialActionPolicy.action("*100#",null,true,true,true,true,false))
        assertEquals(Action.PLACE,DialActionPolicy.action("*100#","*100#",true,true,true,true,false))
    }
    @Test fun backgroundCannotRequestPermissionForConfirmedCode(){
        assertEquals(Action.BLOCKED,DialActionPolicy.action("*100#","*100#",true,true,true,false,false,foreground=false))
    }
}
