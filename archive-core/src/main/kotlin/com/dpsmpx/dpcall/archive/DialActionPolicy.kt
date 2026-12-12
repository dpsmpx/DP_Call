// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** An explicit tap is scoped to the mode displayed to the user. */
object DialActionPolicy{
    enum class Action{BLOCKED,REQUEST_PERMISSION,PLACE,HANDOFF}
    fun action(raw:String,confirmedCode:String?,shownManaged:Boolean,liveManaged:Boolean,
               peerIdle:Boolean,canCall:Boolean,permissionPending:Boolean,
               foreground:Boolean=true,dispatched:Boolean=false):Action{
        val dest=DialInput.parse(raw)?:return Action.BLOCKED
        if(!foreground||dispatched||shownManaged!=liveManaged||permissionPending||
            (dest.kind==DialInput.Kind.SERVICE_CODE&&confirmedCode!=dest.value))return Action.BLOCKED
        return if(liveManaged){
            if(canCall)Action.PLACE else Action.REQUEST_PERMISSION
        }else if(peerIdle)Action.HANDOFF else Action.BLOCKED
    }
}
