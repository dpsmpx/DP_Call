// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Explicit user assertion only. It never infers a match from number, time, or duration. */
data class CallRecordingAssociation(val callKey:SystemCallKey,val recordingId:UUID,val linkedAtMs:Long){
    init{require(linkedAtMs>0)}
}
object CallRecordingAssociations{
    const val MAX_LINKS=20_000
    private fun validate(rows:List<CallRecordingAssociation>){
        require(rows.size<=MAX_LINKS)
        require(rows.map{it.recordingId}.toSet().size==rows.size)
        require(rows.map{it.callKey to it.recordingId}.toSet().size==rows.size)
    }
    fun add(existing:List<CallRecordingAssociation>,calls:List<SystemCallEntry>,recordings:Collection<UUID>,
             callKey:SystemCallKey,recordingId:UUID,linkedAtMs:Long,guard:()->Unit={}):List<CallRecordingAssociation>{
        validate(existing);guard()
        require(calls.any{SystemCallHistory.key(it)==callKey}){"Unknown system call"}
        require(recordingId in recordings){"Unknown archive recording"}
        require(existing.none{it.recordingId==recordingId}){"Recording already linked"}
        require(linkedAtMs>0)
        require(existing.size<MAX_LINKS)
        guard()
        return existing+CallRecordingAssociation(callKey,recordingId,linkedAtMs)
    }
    fun remove(existing:List<CallRecordingAssociation>,callKey:SystemCallKey,recordingId:UUID):List<CallRecordingAssociation>{
        validate(existing)
        val next=existing.filterNot{it.callKey==callKey&&it.recordingId==recordingId}
        require(next.size!=existing.size){"Call recording link not found"}
        return next
    }
    fun forCall(existing:List<CallRecordingAssociation>,callKey:SystemCallKey):List<CallRecordingAssociation>{
        validate(existing);return existing.filter{it.callKey==callKey}
    }
}
internal object CallRecordingAssociationCodec{
    const val MAX_BYTES=2*1024*1024
    const val MAX_ENCRYPTED_BYTES=MAX_BYTES+((MAX_BYTES+AuthenticatedChunks.BLOCK-1)/AuthenticatedChunks.BLOCK)*32+36
    fun write(rows:List<CallRecordingAssociation>,output:OutputStream,guard:()->Unit){
        require(rows.size<=CallRecordingAssociations.MAX_LINKS)
        val out=DataOutputStream(output);out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard();out.writeLong(row.callKey.providerId);out.writeLong(row.callKey.startedAtMs)
            out.writeLong(row.recordingId.mostSignificantBits);out.writeLong(row.recordingId.leastSignificantBits)
            out.writeLong(row.linkedAtMs)
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<CallRecordingAssociation>{
        val data=DataInputStream(input)
        if(data.readInt()!=1)throw IOException("Unsupported call links")
        val count=data.readInt()
        if(count !in 0..CallRecordingAssociations.MAX_LINKS)throw IOException("Invalid call link count")
        val rows=ArrayList<CallRecordingAssociation>(count)
        val pairs=HashSet<Pair<SystemCallKey,UUID>>();val recordings=HashSet<UUID>()
        repeat(count){
            guard()
            val key=SystemCallKey(data.readLong(),data.readLong())
            val id=UUID(data.readLong(),data.readLong())
            val linked=data.readLong()
            val row=CallRecordingAssociation(key,id,linked)
            if(!pairs.add(key to id)||!recordings.add(id))throw IOException("Duplicate call link")
            rows.add(row)
        }
        if(data.read()!=-1)throw IOException("Trailing call link bytes")
        guard();return rows
    }
}
