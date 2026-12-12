// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.util.UUID

/** An explicitly saved history snapshot, independent of the recent-call DataStore.
 * Stable event IDs are used for new rows; legacy identical rows retain maximum
 * multiplicity across snapshots. Conflicting IDs fail closed, never overwrite. */
object ArchivedPeerHistory{
    const val MAX_ENTRIES=2000
    const val MAX_RECENT=500
    const val MAX_VIEW=MAX_ENTRIES+MAX_RECENT
    private fun canonicalUuid(s:String)=runCatching{UUID.fromString(s).toString()==s}.getOrDefault(false)
    internal fun validate(rows:List<PeerHistoryEntry>,limit:Int,guard:()->Unit){
        require(rows.size<=limit){"Peer history capacity"}
        val seen=HashSet<String>()
        for(row in rows){
            guard()
            require(row.code.isNotBlank()&&row.code.length<=128&&row.code.none{it.isISOControl()})
            require(row.name.toByteArray(Charsets.UTF_8).size<=4096&&row.name.none{it.isISOControl()})
            require(row.startedAtMs>0&&row.durationSec>=0)
            require(row.journalIds.size<=64&&row.journalIds.all(::canonicalUuid)&&row.journalIds.distinct().size==row.journalIds.size)
            require(row.eventId==null||(canonicalUuid(row.eventId)&&seen.add(row.eventId))){"Invalid or duplicate event ID"}
        }
        guard()
    }
    fun merge(saved:List<PeerHistoryEntry>,recent:List<PeerHistoryEntry>,guard:()->Unit={}):List<PeerHistoryEntry> =
        combine(saved,recent,MAX_ENTRIES,guard)
    fun view(saved:List<PeerHistoryEntry>,recent:List<PeerHistoryEntry>,guard:()->Unit={}):List<PeerHistoryEntry> =
        combine(saved,recent,MAX_VIEW,guard)
    private fun combine(saved:List<PeerHistoryEntry>,recent:List<PeerHistoryEntry>,limit:Int,guard:()->Unit):List<PeerHistoryEntry>{
        validate(saved,MAX_ENTRIES,guard);validate(recent,MAX_RECENT,guard)
        val byId=saved.mapNotNull{row->row.eventId?.let{it to row}}.toMap()
        val legacyCounts=saved.filter{it.eventId==null}.groupingBy{it}.eachCount().toMutableMap()
        val added=ArrayList<PeerHistoryEntry>()
        for(row in recent){
            guard()
            val id=row.eventId
            if(id!=null){
                val old=byId[id]
                require(old==null||old==row){"Conflicting peer event ID"}
                if(old==null)added.add(row)
            }else{
                val count=legacyCounts[row]?:0
                if(count>0)legacyCounts[row]=count-1 else added.add(row)
            }
        }
        require(saved.size+added.size<=limit){"Peer history capacity"}
        guard()
        return (saved+added).sortedByDescending{it.startedAtMs}
    }
}
internal object ArchivedPeerHistoryCodec{
    const val MAX_BYTES=16*1024*1024
    fun write(rows:List<PeerHistoryEntry>,output:OutputStream,guard:()->Unit){
        ArchivedPeerHistory.validate(rows,ArchivedPeerHistory.MAX_ENTRIES,guard)
        val out=DataOutputStream(output)
        out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard()
            out.writeUTF(row.code);out.writeUTF(row.name);out.writeBoolean(row.incoming);out.writeUTF(row.outcome.name)
            out.writeLong(row.startedAtMs);out.writeLong(row.durationSec)
            out.writeBoolean(row.eventId!=null);row.eventId?.let(out::writeUTF)
            out.writeInt(row.journalIds.size);row.journalIds.forEach(out::writeUTF)
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<PeerHistoryEntry>{
        val data=DataInputStream(input)
        if(data.readInt()!=1)throw IOException("Unsupported peer history")
        val n=data.readInt()
        if(n !in 0..ArchivedPeerHistory.MAX_ENTRIES)throw IOException("Invalid peer history count")
        val rows=ArrayList<PeerHistoryEntry>(n)
        repeat(n){
            guard()
            val code=data.readUTF();val name=data.readUTF();val incoming=data.readBoolean()
            val outcome=try{PeerHistoryOutcome.valueOf(data.readUTF())}catch(_:IllegalArgumentException){throw IOException("Invalid peer outcome")}
            val started=data.readLong();val duration=data.readLong()
            val eventId=if(data.readBoolean())data.readUTF()else null
            val count=data.readInt()
            if(count !in 0..64)throw IOException("Invalid journal count")
            val journals=List(count){data.readUTF()}
            rows.add(PeerHistoryEntry(code,name,incoming,outcome,started,duration,journals,eventId))
        }
        if(data.read()!=-1)throw IOException("Trailing peer history")
        ArchivedPeerHistory.validate(rows,ArchivedPeerHistory.MAX_ENTRIES,guard)
        return rows
    }
}
