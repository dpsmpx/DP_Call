// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.InputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Bounded local-only UTF-8 vCard 3.0/4.0 and vCard 2.1 with legacy encoded names.
 * Unsupported encoded fields fail explicitly instead of silently corrupting names.
 * No URI fetches, photos, arbitrary attachments or remote account access. */
object VCardPhoneImport {
    const val MAX_BYTES=8*1024*1024
    private const val MAX_LINE=64*1024
    private const val MAX_NUMBERS_PER_CARD=256
    private val propertyPrefix=Regex("^[A-Za-z0-9.-]+(?:;[^:]*)?:")
    private fun fieldType(key:String)=key.substringBefore(';').substringAfterLast('.').uppercase(java.util.Locale.ROOT)
    private fun parameters(key:String,name:String):List<String> =
        key.split(';').drop(1).filter{it.substringBefore('=').equals(name,true)}
            .map{it.substringAfter('=',"").uppercase(java.util.Locale.ROOT)}
    private fun quotedName(raw:CharSequence):Boolean {
        val key=raw.toString().substringBefore(':')
        return fieldType(key) in listOf("FN","N") &&
            parameters(key,"ENCODING")==listOf("QUOTED-PRINTABLE")
    }
    private fun decodeLegacyName(value:String,charset:String):String {
        val encoding=when(charset){
            "UTF-8"->Charsets.UTF_8
            "US-ASCII"->Charsets.US_ASCII
            "WINDOWS-1251"->java.nio.charset.Charset.forName("windows-1251")
            "ISO-8859-1"->Charsets.ISO_8859_1
            else->throw IOException("Unsupported vCard name charset")
        }
        val out=java.io.ByteArrayOutputStream(value.length)
        fun hex(c:Char):Int=when(c){
            in '0'..'9'->c-'0'
            in 'A'..'F'->c-'A'+10
            in 'a'..'f'->c-'a'+10
            else->throw IOException("Invalid quoted-printable hex")
        }
        var i=0
        while(i<value.length){
            val c=value[i++]
            when {
                c=='='->{
                    if(i+1>=value.length)throw IOException("Truncated quoted-printable escape")
                    out.write((hex(value[i]) shl 4) or hex(value[i+1]));i+=2
                }
                c in ' '..'~'||c=='\t'->out.write(c.code)
                else->throw IOException("Non-ASCII quoted-printable name")
            }
        }
        return encoding.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString()
    }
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
            val type=fieldType(key)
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
            val encodings=parameters(key,"ENCODING")
            val charsets=parameters(key,"CHARSET")
            if(encodings.size>1||charsets.size>1)throw IOException("Duplicate vCard field parameters")
            val encoding=encodings.singleOrNull()
            val charset=charsets.singleOrNull()?:"UTF-8"
            val decoded=if(encoding=="QUOTED-PRINTABLE"){
                if(version!="2.1"||type !in listOf("FN","N"))throw IOException("Unsupported quoted-printable field")
                decodeLegacyName(value,charset)
            }else{
                if(encoding!=null&&encoding !in listOf("7BIT","8BIT")||charset!="UTF-8")
                    throw IOException("Unsupported vCard field encoding")
                value
            }
            when(type){
                "VERSION"->{if(version!=null)throw IOException("Duplicate vCard version");version=value.trim()}
                "FN"->formatted=unescape(decoded)
                "N"->structured=unescape(decoded.replace(';',' ')).trim()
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
            val previous=pending
            val folded=raw.startsWith(" ")||raw.startsWith("\t")
            if(previous!=null&&previous.endsWith("=")&&quotedName(previous)){
                // A malformed soft break must not consume the next property or card boundary.
                if(!folded&&propertyPrefix.containsMatchIn(raw))throw IOException("Unterminated quoted-printable name")
                val tail=if(folded)raw.substring(1) else raw
                if(previous.length-1+tail.length>MAX_LINE)throw IOException("Folded vCard line limit")
                previous.setLength(previous.length-1)
                previous.append(tail)
            }else if(folded){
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
