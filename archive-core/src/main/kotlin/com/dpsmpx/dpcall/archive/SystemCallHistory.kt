// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException

/** Android system call log provenance, NOT proof of a SIM call or audio identity.
 * Provider IDs are only local deduplication hints, never used to place calls. */
data class SystemCallKey(val providerId:Long,val startedAtMs:Long){
    init{require(providerId>=0 && startedAtMs>0)}
}
enum class SystemCallKind { INCOMING, OUTGOING, MISSED, REJECTED, BLOCKED, ANSWERED_ELSEWHERE, OTHER }
data class SystemCallEntry(val providerId:Long,val startedAtMs:Long,val durationSec:Long,
                           val kind:SystemCallKind,val number:String?){
    init{
        require(providerId>=0 && startedAtMs>0 && durationSec>=0)
        require(number==null || ManagedCallPrivacy.visibleNumber(number,true)==number)
    }
}
data class SystemCallHistoryMerge(val entries:List<SystemCallEntry>,val added:Int)
object SystemCallHistory {
    const val MAX_SCAN=5000
    const val MAX_ENTRIES=20_000
    // Include date to guard against provider row ID reuse. Keep existing copies.
    fun key(row:SystemCallEntry)=SystemCallKey(row.providerId,row.startedAtMs)
    fun merge(existing:List<SystemCallEntry>,incoming:List<SystemCallEntry>,guard:()->Unit={}):SystemCallHistoryMerge{
        require(existing.size<=MAX_ENTRIES && incoming.size<=MAX_SCAN)
        val seen=existing.mapTo(HashSet()){key(it)}
        require(seen.size==existing.size)
        val added=incoming.filter{guard();seen.add(key(it))}
        require(existing.size+added.size<=MAX_ENTRIES){"System history capacity"}
        guard()
        return SystemCallHistoryMerge((existing+added).sortedWith(compareByDescending<SystemCallEntry>{it.startedAtMs}.thenByDescending{it.providerId}),added.size)
    }
    /** Filter both imported rows and the explicit import preview; never infer a hidden number. */
    fun filter(rows:List<SystemCallEntry>,query:String,kind:SystemCallKind?=null,
               privateOnly:Boolean=false):List<SystemCallEntry>{
        return rows.filter{row->
            (kind==null || row.kind==kind) && (!privateOnly || row.number==null) && matches(row,query)
        }
    }

    /** Provider cursors can repeat a row; preserve the first/newest snapshot and stable UI keys. */
    fun uniqueScan(rows:List<SystemCallEntry>):List<SystemCallEntry>{
        require(rows.size<=MAX_SCAN)
        return rows.distinctBy(::key)
    }

    fun matches(row:SystemCallEntry,query:String):Boolean{
        val value=query.trim().take(80)
        if(value.isEmpty())return true
        val normalized=value.filter{it in '0'..'9' || it=='+'}
        if(normalized.isEmpty() || value.any{it !in "0123456789+ ()-.\u00a0"})return false
        return row.number?.contains(normalized)==true
    }
}
internal object SystemCallHistoryCodec{
    const val MAX_BYTES=4*1024*1024
    fun write(rows:List<SystemCallEntry>,output:OutputStream,guard:()->Unit){
        require(rows.size<=SystemCallHistory.MAX_ENTRIES)
        val out=DataOutputStream(output)
        out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard();out.writeLong(row.providerId);out.writeLong(row.startedAtMs);out.writeLong(row.durationSec)
            out.writeUTF(row.kind.name);out.writeBoolean(row.number!=null);row.number?.let(out::writeUTF)
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<SystemCallEntry>{
        val data=DataInputStream(input)
        if(data.readInt()!=1)throw IOException("Unsupported call history")
        val n=data.readInt()
        if(n !in 0..SystemCallHistory.MAX_ENTRIES)throw IOException("Invalid history count")
        val result=ArrayList<SystemCallEntry>(n)
        val seen=HashSet<Pair<Long,Long>>()
        repeat(n){
            guard()
            val id=data.readLong();val started=data.readLong();val duration=data.readLong()
            val kind=try{SystemCallKind.valueOf(data.readUTF())}catch(_:IllegalArgumentException){throw IOException("Invalid call kind")}
            val number=if(data.readBoolean())data.readUTF() else null
            val row=SystemCallEntry(id,started,duration,kind,number)
            if(!seen.add(id to started))throw IOException("Duplicate history row")
            result.add(row)
        }
        if(data.read()!=-1)throw IOException("Trailing history bytes")
        guard();return result
    }
}
