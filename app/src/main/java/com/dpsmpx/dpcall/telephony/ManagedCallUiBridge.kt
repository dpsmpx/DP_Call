// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.os.Looper
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

internal data class ManagedCallUiSnapshot(val owner:UUID?=null,val calls:List<ManagedCallSnapshot> = emptyList())

/** Only InCallService owns the adapter. UI sees immutable snapshots and scoped
 * actions, never platform Call handles. All methods run on the main looper. */
internal object ManagedCallUiBridge {
    private val session=ManagedCallSession()
    private var adapter:ManagedTelecomAdapter?=null
    private val mutable=MutableStateFlow(ManagedCallUiSnapshot())
    val state=mutable.asStateFlow()
    private fun main(){check(Looper.myLooper()==Looper.getMainLooper())}
    fun bind(value:ManagedTelecomAdapter):UUID{
        main()
        val token=session.bind()
        adapter=value
        publish(token)
        return token
    }
    fun publish(token:UUID){
        main()
        if(session.owns(token))mutable.value=ManagedCallUiSnapshot(token,adapter?.state?.value.orEmpty())
    }
    fun dispatch(token:UUID,id:UUID,action:ManagedCallAction,digit:Char?=null):ManagedDispatch{
        main()
        return session.dispatch(token){
            val result=adapter?.dispatch(id,action,digit)?:ManagedDispatch.STALE
            publish(token)
            result
        }
    }
    fun release(token:UUID){
        main()
        if(session.release(token)){
            adapter=null
            mutable.value=ManagedCallUiSnapshot()
        }
    }
}
