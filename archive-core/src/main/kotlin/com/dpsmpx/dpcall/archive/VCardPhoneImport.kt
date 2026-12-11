// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.InputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Bounded local-only UTF-8 vCard 3.0/4.0 and plain UTF-8 2.1 subset.
 * Unsupported encoded fields fail explicitly instead of silently corrupting names.
 * No URI fetches, photos, arbitrary attachments or remote account access. */
object VCardPhoneImport {
    const val MAX_BYTES=8*1024*1024
    private const val MAX_LINE=64*1024
    private const val MAX_NUMBERS_PER_CARD=256
    data class Scan(val rows:List<PhoneContactCandidate>,val skippedNumbers:Int)
    fun read(input:InputStream,guard:()->Unit={}):Scan {
        val stream=input.buffered()
        val rows=LinkedHashMap<String,PhoneContactCandidate>()
        var bytes=0
        var skipped=0
        var active=false
        var version:String?=null
        var formatted=""
        var structured=""
        val numbers=ArrayList<String>()
        fun line():String?{
            val out=java.io.ByteArrayOutputStream()
            while(true){
                val b=stream.read()
                if(b<0 && out.size()==0)return null
                if(b<0)break
                if(++bytes>MAX_BYTES)throw IOException("vCard size limit")
                if(bytes%4096==0)guard()
                if(b==10)break
                if(out.size()>=MAX_LINE)throw IOException("vCard line limit")
                out.write(b)
            }
            return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString().removeSuffix("\r")
        }
        fun unescape(value:String):String=buildString{
            var i=0
            while(i<value.length){
                val c=value[i++]
                if(c=='\\' && i<value.length){
                    val n=value[i++]
                    append(if(n=='n'||n=='N')' ' else n)
                }else append(c)
            }
        }
        fun property(raw:String){
            guard()
            if(raw.isBlank())return
            val split=raw.indexOf(':')
            if(split<1)throw IOException("Invalid vCard property")
            val key=raw.substring(0,split)
            val value=raw.substring(split+1)
            val type=key.substringBefore(';').substringAfterLast('.').uppercase(java.util.Locale.ROOT)
            if(type=="BEGIN"){
                if(active||!value.equals("VCARD",true))throw IOException("Invalid vCard boundary")
                active=true;version=null;formatted="";structured="";numbers.clear();return
            }
            if(!active)throw IOException("vCard property outside card")
            if(type=="END"){
                if(!value.equals("VCARD",true)||version !in listOf("2.1","3.0","4.0"))throw IOException("Unsupported vCard version")
                val name=formatted.ifBlank{structured}
                val group=java.util.UUID.randomUUID().toString()
                for(n in numbers){
                    val candidate=PhoneContactImport.normalize(PhoneContactCandidate(name,n,PhoneContactSource.VCF,groupId=group))
                    if(candidate==null)skipped++ else {
                        rows.putIfAbsent(candidate.number,candidate)
                        if(rows.size>PhoneContactImport.MAX_CONTACTS)throw IOException("vCard contact limit")
                    }
                }
                active=false;return
            }
            if(type !in listOf("VERSION","FN","N","TEL"))return
            val params=key.substringAfter(';',"").uppercase(java.util.Locale.ROOT)
            if(params.split(';').any{it.startsWith("ENCODING=")&&it !in listOf("ENCODING=8BIT","ENCODING=7BIT")}||
                params.split(';').any{it.startsWith("CHARSET=")&&it!="CHARSET=UTF-8"})
                throw IOException("Unsupported vCard field encoding")
            when(type){
                "VERSION"->{if(version!=null)throw IOException("Duplicate vCard version");version=value.trim()}
                "FN"->formatted=unescape(value)
                "N"->structured=unescape(value.replace(';',' ')).trim()
                "TEL"->{
                    if(numbers.size>=MAX_NUMBERS_PER_CARD)throw IOException("Too many numbers in card")
                    // Reject parameters/extensions rather than changing dialing semantics.
                    val n=unescape(value).trim()
                    numbers.add(if(n.startsWith("tel:",true))n.substring(4) else n)
                }
            }
        }
        var pending:StringBuilder?=null
        var first=true
        while(true){
            guard()
            var raw=line()?:break
            if(first){raw=raw.removePrefix("\uFEFF");first=false}
            if(raw.startsWith(" ")||raw.startsWith("\t")){
                val old=pending?:throw IOException("Orphan vCard folding")
                if(old.length+raw.length-1>MAX_LINE)throw IOException("Folded vCard line limit")
                old.append(raw.substring(1))
            }else{
                pending?.let{property(it.toString())}
                pending=StringBuilder(raw)
            }
        }
        pending?.let{property(it.toString())}
        if(active)throw IOException("Truncated vCard")
        guard()
        return Scan(rows.values.toList(),skipped)
    }
}
