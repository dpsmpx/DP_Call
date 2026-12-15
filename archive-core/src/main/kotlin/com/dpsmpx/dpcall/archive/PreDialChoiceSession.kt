// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Main-thread scoped UI authorization. Invalidating an explicit choice never silently
 * selects the default account. Old render callbacks must match the current revision. */
class PreDialChoiceSession<T:Any>{
    data class Snapshot(val revision:Long=0,val options:List<ManagedAccountChoice> = emptyList(),
                        val selected:UUID?=null,val checked:Boolean=false){
        val ready:Boolean get()=selected==null||options.any{it.token==selected}
    }
    val selection=PreDialAccountSelection<T>()
    var snapshot=Snapshot()
        private set

    fun current(expected:Snapshot):Boolean=expected==snapshot
    fun invalidate():Snapshot{
        selection.clear()
        snapshot=Snapshot(snapshot.revision+1,selected=snapshot.selected,checked=snapshot.checked)
        return snapshot
    }
    fun refresh(expected:Snapshot,raw:String,allowed:Boolean,accounts:List<T>,label:(T)->String?={null}):Snapshot{
        if(!current(expected))return snapshot
        val options=selection.offer(raw,allowed,accounts,label)
        snapshot=Snapshot(snapshot.revision+1,options,snapshot.selected,true)
        return snapshot
    }
    fun choose(expected:Snapshot,token:UUID?):Snapshot{
        if(!current(expected)|| (token!=null&&snapshot.options.none{it.token==token}))return snapshot
        snapshot=snapshot.copy(revision=snapshot.revision+1,selected=token)
        return snapshot
    }
    fun canDispatch(expected:Snapshot):Boolean=current(expected)&&snapshot.ready
}
