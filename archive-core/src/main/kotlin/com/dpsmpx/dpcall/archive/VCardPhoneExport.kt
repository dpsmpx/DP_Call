// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/** Explicit plaintext export, UTF-8 vCard 3.0. No automatic backup or network. */
object VCardPhoneExport {
    private fun escape(s:String)=s.replace("\\","\\\\").replace(";","\\;").replace(",","\\,")
        .replace("\r"," ").replace("\n","\\n")
    /** RFC-style folding at UTF-8 octet boundaries; continuation space counts. */
    private fun line(out:OutputStream,value:String) {
        var used=0
        var i=0
        while(i<value.length){
            val cp=value.codePointAt(i)
            val bytes=String(Character.toChars(cp)).toByteArray(Charsets.UTF_8)
            if(used+bytes.size>75){
                out.write("\r\n ".toByteArray(Charsets.US_ASCII))
                used=1
            }
            out.write(bytes);used+=bytes.size;i+=Character.charCount(cp)
        }
        out.write("\r\n".toByteArray(Charsets.US_ASCII))
    }
    /** Prevalidate and encode before opening a destination; bounded by import limit. */
    fun encode(rows:List<PhoneContactCandidate>,guard:()->Unit={}):ByteArray {
        require(rows.size<=PhoneContactImport.MAX_CONTACTS)
        val unique=HashSet<String>()
        val normalized=rows.map{
            guard()
            val n=PhoneContactImport.normalize(it)?:throw IOException("Invalid contact")
            if(!unique.add(n.number))throw IOException("Duplicate contact")
            n
        }
        val out=ByteArrayOutputStream()
        // Preserve distinct per-number names: a renamed number gets its own card.
        for(group in PhoneContactImport.groups(normalized)){
            for((name,numbers) in group.rows.groupBy{it.name}){
                guard()
                // Import contract permits at most 256 numbers per card.
                for(batch in numbers.chunked(256)){
                    line(out,"BEGIN:VCARD")
                    line(out,"VERSION:3.0")
                    line(out,"FN:"+escape(name))
                    line(out,"N:"+escape(name)+";;;;")
                    for(row in batch)line(out,"TEL:"+row.number)
                    line(out,"END:VCARD")
                    if(out.size()>VCardPhoneImport.MAX_BYTES)throw IOException("Export size limit")
                }
            }
        }
        guard()
        return out.toByteArray()
    }
}
