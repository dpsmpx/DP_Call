// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.os.Looper
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

internal data class ManagedCallUiSnapshot(val owner:UUID?=null,val calls:List<ManagedCallSnapshot> = emptyList(),
                                         val audio:ManagedAudioSnapshot=ManagedAudioSnapshot())

/** Only InCallService owns the adapter. UI sees immutable snapshots and scoped actions. */
internal object ManagedCallUiBridge {
    private val session=ManagedCallSession()
    private var adapter:ManagedTelecomAdapter?=null
    private var route:((String)->ManagedDispatch)?=null
    private var mute:((Boolean)->ManagedDispatch)?=null
    private var allowed:(()->Boolean)?=null
    private val mutable=MutableStateFlow(ManagedCallUiSnapshot())
    val state=mutable.asStateFlow()
    // Fail closed during binding or temporarily unreadable Telecom snapshots.
    fun occupiesCallSession():Boolean=state.value.owner!=null
    private fun main(){check(Looper.myLooper()==Looper.getMainLooper())}
    fun bind(value:ManagedTelecomAdapter,routeAction:(String)->ManagedDispatch,muteAction:(Boolean)->ManagedDispatch,
             hasRole:()->Boolean):UUID{
        main()
        val token=session.bind()
        adapter=value;route=routeAction;mute=muteAction;allowed=hasRole
        mutable.value=ManagedCallUiSnapshot(token,value.state.value)
        return token
    }
    fun owns(token:UUID):Boolean=session.owns(token)
    fun publish(token:UUID){
        main()
        if(session.owns(token))mutable.value=mutable.value.copy(calls=adapter?.state?.value.orEmpty())
    }
    fun publishAudio(token:UUID,audio:ManagedAudioSnapshot){
        main()
        if(session.owns(token))mutable.value=mutable.value.copy(audio=audio)
    }
    fun dispatch(token:UUID,id:UUID,action:ManagedCallAction,digit:Char?=null):ManagedDispatch{
        main()
        return session.dispatch(token){
            if(allowed?.invoke()!=true)return@dispatch ManagedDispatch.UNAVAILABLE
            val result=adapter?.dispatch(id,action,digit)?:ManagedDispatch.STALE
            publish(token)
            result
        }
    }
    fun conference(token:UUID,id:UUID,target:UUID):ManagedDispatch{
        main()
        return session.dispatch(token){
            if(allowed?.invoke()!=true)ManagedDispatch.UNAVAILABLE
            else adapter?.conference(id,target)?:ManagedDispatch.STALE
        }
    }
    fun selectAccount(token:UUID,id:UUID,choice:UUID):ManagedDispatch{
        main()
        return session.dispatch(token){
            if(allowed?.invoke()!=true)ManagedDispatch.UNAVAILABLE
            else adapter?.selectAccount(id,choice)?:ManagedDispatch.STALE
        }
    }
    fun notificationAction(token:UUID,id:UUID,action:ManagedCallAction):ManagedDispatch{
        main()
        if(!session.owns(token))return ManagedDispatch.STALE
        if(!ManagedCallPresentation.notificationActionAllowed(mutable.value.calls,id,action))return ManagedDispatch.UNAVAILABLE
        return dispatch(token,id,action)
    }
    fun changeRoute(token:UUID,id:String):ManagedDispatch{
        main()
        return session.dispatch(token){
            if(allowed?.invoke()!=true || !mutable.value.audio.permitsRoute(id))ManagedDispatch.UNAVAILABLE
            else route?.invoke(id)?:ManagedDispatch.STALE
        }
    }
    fun changeMute(token:UUID,value:Boolean):ManagedDispatch{
        main()
        return session.dispatch(token){
            if(allowed?.invoke()!=true || mutable.value.audio.muted==null)ManagedDispatch.UNAVAILABLE
            else mute?.invoke(value)?:ManagedDispatch.STALE
        }
    }
    fun release(token:UUID){
        main()
        if(session.release(token)){
            adapter=null;route=null;mute=null;allowed=null
            mutable.value=ManagedCallUiSnapshot()
        }
    }
}
