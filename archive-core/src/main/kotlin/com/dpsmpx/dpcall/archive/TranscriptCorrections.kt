// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

/** Manual text corrections retain the first recognized text, model, timestamps
 * and speaker review. Audio remains immutable. No AI or inferred text is added. */
object TranscriptCorrections{
    const val MAX_TEXT_BYTES=64*1024
    fun validText(text:String):Boolean{
        if(text.isBlank()||text.length>MAX_TEXT_BYTES||text.toByteArray(Charsets.UTF_8).size>MAX_TEXT_BYTES)return false
        if(text.any{it.isISOControl()&&it!='\n'&&it!='\t'&&it!='\r'})return false
        // UTF-8 conversion otherwise silently replaces unpaired UTF-16 surrogates.
        var i=0
        while(i<text.length){
            val ch=text[i++]
            if(ch.isHighSurrogate()){
                if(i==text.length||!text[i++].isLowSurrogate())return false
            }else if(ch.isLowSurrogate())return false
        }
        return true
    }
    fun edit(value:LocalTranscript,index:Int,fingerprint:String,replacement:String?):LocalTranscript{
        require(index in value.segments.indices)
        val old=value.segments[index]
        require(TaskSourceFingerprint.of(old)==fingerprint){"Segment changed"}
        val original=value.originalTexts[index]?:old.text
        val next=replacement?:original
        require(validText(next)){"Invalid correction text"}
        if(next==old.text)return value
        val originals=value.originalTexts.toMutableMap()
        if(next==original)originals.remove(index)else originals[index]=original
        return value.copy(segments=value.segments.toMutableList().apply{set(index,old.copy(text=next))},originalTexts=originals)
    }
}
