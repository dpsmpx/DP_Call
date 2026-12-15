// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.Locale
import java.util.Collections

class AnalysisTemplateDraft(val name:String,kinds:Set<NoteKind>){
    val kinds:Set<NoteKind> = ConversationAnalysisTemplate(kinds).kinds
    init{require(SavedAnalysisTemplates.validName(name))}
}

class SavedAnalysisTemplate(val id:UUID,val revision:UUID,val name:String,kinds:Set<NoteKind>){
    val kinds:Set<NoteKind> = ConversationAnalysisTemplate(kinds).kinds
    init{require(SavedAnalysisTemplates.validName(name))}
    override fun equals(other:Any?):Boolean=other is SavedAnalysisTemplate&&id==other.id&&
        revision==other.revision&&name==other.name&&kinds==other.kinds
    override fun hashCode():Int=listOf(id,revision,name,kinds).hashCode()
}

object SavedAnalysisTemplates{
    const val MAX_TEMPLATES=32
    const val MAX_NAME_BYTES=128
    fun validName(name:String)=name.isNotBlank()&&name==name.trim()&&name.length<=MAX_NAME_BYTES&&
        name.none{it.isISOControl()}&&name.toByteArray(Charsets.UTF_8).size<=MAX_NAME_BYTES&&
        name==String(name.toByteArray(Charsets.UTF_8),Charsets.UTF_8)
    fun nameKey(name:String)=java.text.Normalizer.normalize(name,java.text.Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    internal fun validate(rows:List<SavedAnalysisTemplate>,guard:()->Unit){
        require(rows.size<=MAX_TEMPLATES)
        val ids=HashSet<UUID>();val names=HashSet<String>()
        for(row in rows){
            guard()
            require(ids.add(row.id)&&names.add(nameKey(row.name))&&validName(row.name)&&row.kinds.isNotEmpty())
        }
        guard()
    }
    fun update(rows:List<SavedAnalysisTemplate>,expected:SavedAnalysisTemplate?,draft:AnalysisTemplateDraft?,
        guard:()->Unit={}):List<SavedAnalysisTemplate>{
        validate(rows,guard)
        if(expected!=null)require(rows.singleOrNull{it.id==expected.id}==expected){"Template changed"}
        if(draft==null){
            require(expected!=null)
            guard()
            return Collections.unmodifiableList(rows.filterNot{it.id==expected.id})
        }
        require(expected!=null||rows.size<MAX_TEMPLATES)
        require(rows.none{it.id!=expected?.id&&nameKey(it.name)==nameKey(draft.name)}){"Duplicate template name"}
        if(expected!=null&&expected.name==draft.name&&expected.kinds==draft.kinds)return rows
        val updated=SavedAnalysisTemplate(expected?.id?:UUID.randomUUID(),UUID.randomUUID(),draft.name,draft.kinds)
        val next=if(expected==null)rows+updated else rows.map{if(it.id==expected.id)updated else it}
        validate(next,guard)
        return Collections.unmodifiableList(next)
    }
}
internal object SavedAnalysisTemplatesCodec{
    const val MAX_BYTES=64*1024
    fun write(rows:List<SavedAnalysisTemplate>,output:OutputStream,guard:()->Unit){
        SavedAnalysisTemplates.validate(rows,guard)
        val out=DataOutputStream(output);out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard()
            for(id in listOf(row.id,row.revision)){out.writeLong(id.mostSignificantBits);out.writeLong(id.leastSignificantBits)}
            out.writeUTF(row.name);out.writeInt(row.kinds.size)
            row.kinds.sortedBy{it.name}.forEach{out.writeUTF(it.name)}
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<SavedAnalysisTemplate>{
        guard()
        val data=DataInputStream(input)
        require(data.readInt()==1)
        val count=data.readInt();require(count in 0..SavedAnalysisTemplates.MAX_TEMPLATES)
        val rows=ArrayList<SavedAnalysisTemplate>(count)
        repeat(count){
            guard()
            val id=UUID(data.readLong(),data.readLong());val revision=UUID(data.readLong(),data.readLong())
            val name=data.readUTF();val n=data.readInt();require(n in 1..NoteKind.entries.size)
            val kinds=HashSet<NoteKind>()
            repeat(n){require(kinds.add(NoteKind.valueOf(data.readUTF())))}
            rows.add(SavedAnalysisTemplate(id,revision,name,kinds))
        }
        require(data.read()==-1)
        SavedAnalysisTemplates.validate(rows,guard)
        return Collections.unmodifiableList(rows)
    }
}
