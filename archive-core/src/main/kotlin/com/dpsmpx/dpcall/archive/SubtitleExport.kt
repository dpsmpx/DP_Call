// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.Locale

/** Streaming, literal subtitles. Never invent timings for invalid cues. */
object SubtitleExport{
    fun validate(value:LocalTranscript,guard:()->Unit={}){
        guard()
        for(row in value.segments){
            guard()
            require(row.endMs>row.startMs){"Subtitle cue has zero duration"}
            require(row.text.any{!it.isWhitespace()}&&row.text.none{
                it.isISOControl()&&it!='\r'&&it!='\n'&&it!='\t'
            }){"Invalid subtitle text"}
            require(row.text==String(row.text.toByteArray(Charsets.UTF_8),Charsets.UTF_8)){"Invalid Unicode"}
        }
        guard()
    }

    fun write(value:LocalTranscript,format:TranscriptExportFormat,output:OutputStream,guard:()->Unit={}){
        require(format.isSubtitle)
        validate(value,guard)
        val out=OutputStreamWriter(output,Charsets.UTF_8).buffered(8192)
        fun put(text:String){guard();out.write(text)}
        val srt=format==TranscriptExportFormat.SRT
        if(!srt)put("WEBVTT\n\n")
        for((i,row) in value.segments.withIndex()){
            guard()
            if(srt)put((i+1).toString()+"\n")
            put(timestamp(row.startMs,srt)+" --> "+timestamp(row.endMs,srt)+"\n")
            for(line in row.text.lineSequence()){
                guard()
                // Empty lines delimit cues in both formats; they cannot be embedded.
                if(line.isBlank())continue
                put(escape(line,guard));put("\n")
            }
            put("\n")
        }
        guard();out.flush();guard()
    }

    private fun timestamp(ms:Long,srt:Boolean):String{
        val sec=ms/1000
        return String.format(Locale.ROOT,"%02d:%02d:%02d%s%03d",
            sec/3600,sec/60%60,sec%60,if(srt)"," else ".",ms%1000)
    }

    private fun escape(line:String,guard:()->Unit):String=buildString{
        for((i,ch) in line.withIndex()){
            if(i%1024==0)guard()
            when(ch){
                '&'->append("&amp;")
                '<'->append("&lt;")
                '>'->append("&gt;")
                else->append(ch)
            }
        }
    }
}
