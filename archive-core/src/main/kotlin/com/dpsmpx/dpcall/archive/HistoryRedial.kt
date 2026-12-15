// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** An inert destination for existing confirmation UI, never authority to call. */
object HistoryRedial{
    fun number(entry:SystemCallEntry):String?{
        val value=entry.number?:return null
        val parsed=DialInput.parse(value)?:return null
        return value.takeIf{parsed.kind==DialInput.Kind.NUMBER&&parsed.value==value}
    }
    fun peerCode(entry:PeerHistoryEntry,valid:(String)->Boolean):String?{
        val code=entry.code
        if(code.length!=52||code.any{it !in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"})return null
        return code.takeIf(valid)
    }
    fun systemTarget(entry:SystemCallEntry,rows:List<SystemCallEntry>):String?{
        if(rows.size>SystemCallHistory.MAX_ENTRIES)return null
        val current=rows.singleOrNull{SystemCallHistory.key(it)==SystemCallHistory.key(entry)}
        return if(current==entry)number(entry)else null
    }
    fun peerTarget(entry:PeerHistoryEntry,rows:List<PeerHistoryEntry>,valid:(String)->Boolean):String?{
        if(rows.size>ArchivedPeerHistory.MAX_VIEW||entry !in rows)return null
        return peerCode(entry,valid)
    }
    fun canOpen(historyOpen:Boolean,noPreview:Boolean,resumed:Boolean,busy:Boolean,authorized:Boolean,callsPermit:Boolean):Boolean=
        historyOpen&&noPreview&&resumed&&!busy&&authorized&&callsPermit
}
