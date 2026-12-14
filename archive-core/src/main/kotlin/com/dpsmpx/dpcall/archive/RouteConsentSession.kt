// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Exact immutable consent target and a monotonic render revision. No persistent approval. */
class RouteConsentSession<T:Any> {
    var revision=0L
        private set
    private var approved:T?=null
    fun current(expected:Long)=revision==expected
    fun change(expected:Long):Boolean{
        if(!current(expected))return false
        invalidate();return true
    }
    fun invalidate(){revision++;approved=null}
    fun approve(expected:Long,target:T?):Boolean{
        if(!current(expected))return false
        revision++;approved=target;return true
    }
    fun claim(expected:Long,target:T):Boolean{
        if(!current(expected)||approved!=target)return false
        approved=null
        return true
    }
}

/** All paths in one chooser share a synchronous dispatch lock. */
class RouteChoiceGate {
    private var next=0L
    private var owner:Long?=null
    fun begin():Long?{
        if(owner!=null)return null
        return (++next).also{owner=it}
    }
    fun owns(ticket:Long)=owner==ticket
    fun end(ticket:Long){if(owns(ticket))owner=null}
    fun invalidate(){owner=null;next++}
}
