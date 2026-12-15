// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class ContactNoteKind{PEER,NUMBER}
data class PrivateContactNoteKey(val kind:ContactNoteKind,val value:String){
    init{require(when(kind){
        ContactNoteKind.PEER->value.length in listOf(26,52)&&value.all{it in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"}
        ContactNoteKind.NUMBER->DialInput.parse(value)?.let{it.kind==DialInput.Kind.NUMBER&&it.value==value}==true
    })}
}
data class PrivateContactNote(val key:PrivateContactNoteKey,val text:String,val revision:UUID){
    init{require(PrivateContactNotes.validText(text))}
}
object PrivateContactNotes{
    const val MAX_NOTES=1024
    const val MAX_TEXT_BYTES=4096
    fun validText(text:String)=text.length<=MAX_TEXT_BYTES&&text.isNotBlank()&&
        text.toByteArray(Charsets.UTF_8).size<=MAX_TEXT_BYTES&&text.none{it.isISOControl()&&it!='\n'&&it!='\t'}&&
        text==String(text.toByteArray(Charsets.UTF_8),Charsets.UTF_8)
    internal fun validate(rows:List<PrivateContactNote>,guard:()->Unit){
        require(rows.size<=MAX_NOTES)
        val seen=HashSet<PrivateContactNoteKey>()
        for(row in rows){guard();require(seen.add(row.key)&&validText(row.text))}
        guard()
    }
    fun update(rows:List<PrivateContactNote>,key:PrivateContactNoteKey,expected:PrivateContactNote?,text:String?,
        guard:()->Unit={}):List<PrivateContactNote>{
        validate(rows,guard)
        val old=rows.singleOrNull{it.key==key}
        require(old==expected){"Note changed"}
        if(text==null){require(old!=null);guard();return rows.filterNot{it.key==key}}
        require(validText(text))
        if(old?.text==text)return rows
        require(old!=null||rows.size<MAX_NOTES)
        val note=PrivateContactNote(key,text,UUID.randomUUID())
        guard()
        return if(old==null)rows+note else rows.map{if(it.key==key)note else it}
    }
}
internal object PrivateContactNotesCodec{
    const val MAX_BYTES=8*1024*1024
    fun write(rows:List<PrivateContactNote>,output:OutputStream,guard:()->Unit){
        PrivateContactNotes.validate(rows,guard)
        val out=DataOutputStream(output);out.writeInt(1);out.writeInt(rows.size)
        for(row in rows){
            guard();out.writeUTF(row.key.kind.name);out.writeUTF(row.key.value)
            out.writeLong(row.revision.mostSignificantBits);out.writeLong(row.revision.leastSignificantBits)
            out.writeUTF(row.text)
        }
        out.flush();guard()
    }
    fun read(input:InputStream,guard:()->Unit):List<PrivateContactNote>{
        val data=DataInputStream(input)
        if(data.readInt()!=1)throw IOException("Unsupported contact notes")
        val n=data.readInt()
        if(n !in 0..PrivateContactNotes.MAX_NOTES)throw IOException("Invalid note count")
        val rows=ArrayList<PrivateContactNote>(n)
        repeat(n){
            guard()
            val key=PrivateContactNoteKey(ContactNoteKind.valueOf(data.readUTF()),data.readUTF())
            val revision=UUID(data.readLong(),data.readLong())
            rows.add(PrivateContactNote(key,data.readUTF(),revision))
        }
        if(data.read()!=-1)throw IOException("Trailing note bytes")
        PrivateContactNotes.validate(rows,guard)
        return rows
    }
}
