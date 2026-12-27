// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.Normalizer
import java.util.Collections
import java.util.Locale
import java.util.UUID

class RecordingLabelDraft(val title:String,tags:List<String>){
    val tags:List<String> = Collections.unmodifiableList(tags.toList())
    init{require(RecordingLabels.validDraft(title,this.tags))}
    override fun equals(other:Any?)=other is RecordingLabelDraft&&title==other.title&&tags==other.tags
    override fun hashCode()=31*title.hashCode()+tags.hashCode()
}
data class RecordingLabel(val recordingId:UUID,val audioHash:String,val revision:UUID,val draft:RecordingLabelDraft){
    init{require(audioHash.length==64&&audioHash.all{it in "0123456789abcdef"})}
}
object RecordingLabels{
    const val MAX_RECORDS=2048
    const val MAX_TAGS=12
    const val MAX_TITLE_BYTES=256
    const val MAX_TAG_BYTES=64
    private fun key(text:String)=Normalizer.normalize(text,Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    private fun validText(text:String,max:Int,empty:Boolean)=
        (empty||text.isNotBlank())&&text==text.trim()&&text.length<=max&&text.none{it.isISOControl()}&&
        text.toByteArray(Charsets.UTF_8).size<=max&&text==String(text.toByteArray(Charsets.UTF_8),Charsets.UTF_8)
    fun validDraft(title:String,tags:List<String>)=validText(title,MAX_TITLE_BYTES,true)&&
        (title.isNotBlank()||tags.isNotEmpty())&&tags.size<=MAX_TAGS&&
        tags.all{validText(it,MAX_TAG_BYTES,false)}&&tags.map(::key).distinct().size==tags.size
    internal fun validate(rows:List<RecordingLabel>,guard:()->Unit){
        require(rows.size<=MAX_RECORDS)
        val ids=HashSet<UUID>()
        for(row in rows){guard();require(ids.add(row.recordingId)&&validDraft(row.draft.title,row.draft.tags))}
        guard()
    }
    fun forRecord(rows:List<RecordingLabel>,record:ArchiveRecording,guard:()->Unit={}):RecordingLabel?{
        validate(rows,guard)
        return rows.singleOrNull{it.recordingId==record.id}?.also{require(it.audioHash==record.sha256);guard()}
    }
    fun current(rows:List<RecordingLabel>,records:List<ArchiveRecording>,guard:()->Unit={}):List<RecordingLabel>{
        validate(rows,guard)
        val catalog=HashMap<UUID,ArchiveRecording>();val duplicates=HashSet<UUID>()
        for(record in records){guard();if(catalog.put(record.id,record)!=null)duplicates.add(record.id)}
        return Collections.unmodifiableList(rows.filter{
            guard();it.recordingId !in duplicates&&catalog[it.recordingId]?.sha256==it.audioHash
        }).also{guard()}
    }
    fun update(rows:List<RecordingLabel>,record:ArchiveRecording,expected:RecordingLabel?,draft:RecordingLabelDraft?,
        guard:()->Unit={}):List<RecordingLabel>{
        val old=forRecord(rows,record,guard)
        require(old==expected){"Label changed"}
        if(draft==null){require(old!=null);guard();return Collections.unmodifiableList(rows.filterNot{it.recordingId==record.id})}
        if(old?.draft==draft)return rows
        require(old!=null||rows.size<MAX_RECORDS)
        val next=RecordingLabel(record.id,record.sha256,UUID.randomUUID(),draft)
        val result=if(old==null)rows+next else rows.map{if(it.recordingId==record.id)next else it}
        validate(result,guard)
        return Collections.unmodifiableList(result)
    }
    /** Shared with transcript searches. Only pass drafts from the verified current catalog. */
    internal fun matcher(query: String): (ArchiveRecording, RecordingLabelDraft?) -> Boolean {
        require(query.length <= 256)
        val needle = key(query.trim())
        return { record, draft ->
            key(record.displayName).contains(needle) || draft?.let {
                key(it.title).contains(needle) || it.tags.any { tag -> key(tag).contains(needle) }
            } == true
        }
    }

    fun filter(records: List<ArchiveRecording>, labels: List<RecordingLabel>, query: String): List<ArchiveRecording> {
        val matches = matcher(query)
        val current = current(labels, records).associateBy { it.recordingId }
        if (query.isBlank()) return records
        return records.filter { matches(it, current[it.id]?.draft) }
    }
}
internal object RecordingLabelCodec{
    const val MAX_BYTES=4*1024*1024
    fun write(rows:List<RecordingLabel>,output:OutputStream,guard:()->Unit){
        RecordingLabels.validate(rows,guard)
        val out=DataOutputStream(output);out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard()
            for(id in listOf(row.recordingId,row.revision)){out.writeLong(id.mostSignificantBits);out.writeLong(id.leastSignificantBits)}
            out.writeUTF(row.audioHash);out.writeUTF(row.draft.title);out.writeInt(row.draft.tags.size)
            row.draft.tags.forEach{guard();out.writeUTF(it)}
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<RecordingLabel>{
        guard()
        val data=DataInputStream(input);require(data.readInt()==1)
        val n=data.readInt();require(n in 0..RecordingLabels.MAX_RECORDS)
        fun uuid()=UUID(data.readLong(),data.readLong())
        val rows=List(n){
            guard()
            val id=uuid();val revision=uuid();val hash=data.readUTF();val title=data.readUTF()
            val count=data.readInt();require(count in 0..RecordingLabels.MAX_TAGS)
            RecordingLabel(id,hash,revision,RecordingLabelDraft(title,List(count){guard();data.readUTF()}))
        }
        require(data.read()==-1);RecordingLabels.validate(rows,guard)
        return Collections.unmodifiableList(rows)
    }
}
