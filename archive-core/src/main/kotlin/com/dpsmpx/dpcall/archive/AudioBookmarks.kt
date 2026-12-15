// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.Collections

data class AudioBookmarkDraft(val positionMs:Long,val name:String){
    init{require(positionMs in 0..Int.MAX_VALUE.toLong()&&AudioBookmarks.validName(name))}
}
data class AudioBookmark(val id:UUID,val revision:UUID,val recordingId:UUID,val audioHash:String,val positionMs:Long,val name:String){
    init{require(audioHash.length==64&&audioHash.all{it in "0123456789abcdef"});AudioBookmarkDraft(positionMs,name)}
}
object AudioBookmarks{
    const val MAX_TOTAL=1024
    const val MAX_PER_RECORD=64
    const val MAX_NAME_BYTES=128
    fun validName(name:String)=name.isNotBlank()&&name==name.trim()&&name.length<=MAX_NAME_BYTES&&
        name.none{it.isISOControl()}&&name.toByteArray(Charsets.UTF_8).size<=MAX_NAME_BYTES&&
        name==String(name.toByteArray(Charsets.UTF_8),Charsets.UTF_8)
    internal fun validate(rows:List<AudioBookmark>,guard:()->Unit){
        require(rows.size<=MAX_TOTAL)
        val ids=HashSet<UUID>();val counts=HashMap<UUID,Int>()
        for(row in rows){
            guard();require(ids.add(row.id))
            val n=(counts[row.recordingId]?:0)+1;require(n<=MAX_PER_RECORD);counts[row.recordingId]=n
        }
        guard()
    }
    fun forRecord(rows:List<AudioBookmark>,record:ArchiveRecording,guard:()->Unit={}):List<AudioBookmark>{
        validate(rows,guard)
        return Collections.unmodifiableList(rows.filter{guard();it.recordingId==record.id&&it.audioHash==record.sha256}
            .sortedWith(compareBy<AudioBookmark>{it.positionMs}.thenBy{it.id})).also{guard()}
    }
    fun update(rows:List<AudioBookmark>,record:ArchiveRecording,expected:AudioBookmark?,draft:AudioBookmarkDraft?,
        guard:()->Unit={}):List<AudioBookmark>{
        validate(rows,guard)
        if(expected!=null)require(expected.recordingId==record.id&&expected.audioHash==record.sha256&&
            rows.singleOrNull{it.id==expected.id}==expected){"Bookmark changed"}
        if(draft==null){require(expected!=null);guard();return Collections.unmodifiableList(rows.filterNot{it.id==expected.id})}
        if(expected!=null&&expected.positionMs==draft.positionMs&&expected.name==draft.name)return rows
        require(expected!=null||rows.size<MAX_TOTAL)
        val next=AudioBookmark(expected?.id?:UUID.randomUUID(),UUID.randomUUID(),record.id,record.sha256,draft.positionMs,draft.name)
        val result=if(expected==null)rows+next else rows.map{if(it.id==expected.id)next else it}
        validate(result,guard)
        return Collections.unmodifiableList(result)
    }
}
internal object AudioBookmarkCodec{
    const val MAX_BYTES=512*1024
    fun write(rows:List<AudioBookmark>,output:OutputStream,guard:()->Unit){
        AudioBookmarks.validate(rows,guard)
        val out=DataOutputStream(output);out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard()
            for(id in listOf(row.id,row.revision,row.recordingId)){out.writeLong(id.mostSignificantBits);out.writeLong(id.leastSignificantBits)}
            out.writeUTF(row.audioHash);out.writeLong(row.positionMs);out.writeUTF(row.name)
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<AudioBookmark>{
        guard()
        val data=DataInputStream(input);require(data.readInt()==1)
        val n=data.readInt();require(n in 0..AudioBookmarks.MAX_TOTAL)
        fun uuid()=UUID(data.readLong(),data.readLong())
        val rows=List(n){guard();AudioBookmark(uuid(),uuid(),uuid(),data.readUTF(),data.readLong(),data.readUTF())}
        require(data.read()==-1);AudioBookmarks.validate(rows,guard)
        return Collections.unmodifiableList(rows)
    }
}
