// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.util.UUID

enum class TranscriptExportFormat(val extension:String,val mime:String){
    TXT("txt","text/plain"), MARKDOWN("md","text/markdown"), JSON("json","application/json"),
    SRT("srt","application/x-subrip"), VTT("vtt","text/vtt"), WAV("wav","audio/wav");
    val isAudio:Boolean get()=this==WAV
    val isSubtitle:Boolean get()=this==SRT||this==VTT
    companion object{
        val transcriptFormats:List<TranscriptExportFormat> get()=entries.filterNot{it.isAudio}
        val analysisFormats:List<TranscriptExportFormat> get()=transcriptFormats.filterNot{it.isSubtitle}
    }
}

/** Explicit plaintext export; no original recognition, audio, contacts or tasks. */
object TranscriptExport{
    fun write(id:UUID,value:LocalTranscript,format:TranscriptExportFormat,output:OutputStream,guard:()->Unit={}){
        guard()
        require(!format.isAudio)
        if(format.isSubtitle){
            SubtitleExport.write(value,format,output,guard)
            return
        }
        val out=OutputStreamWriter(output,Charsets.UTF_8).buffered(8192)
        fun put(text:String){guard();out.write(text)}
        if(format==TranscriptExportFormat.JSON){
            put("{\"schema\":1,\"recordingId\":\"$id\",\"model\":")
            quoted(out,value.model.id,guard)
            put(",\"modelRevision\":");quoted(out,value.model.revision,guard)
            put(",\"language\":\"ru\",\"segments\":[")
            value.segments.forEachIndexed{index,row->
                if(index>0)put(",")
                put("{\"startMs\":"+row.startMs+",\"endMs\":"+row.endMs+",\"speaker\":")
                if(row.speaker==null)put("null")else quoted(out,row.speaker,guard)
                put(",\"corrected\":"+(index in value.originalTexts)+",\"text\":")
                quoted(out,row.text,guard);put("}")
            }
            put("]}\n")
        }else{
            if(format==TranscriptExportFormat.MARKDOWN)put("# DP Call transcript\n\n")
            put("DP Call: $id\n\n")
            for((index,row) in value.segments.withIndex()){
                val label=row.speaker?.let{SpeakerLabels.number(it)?.let{n->"speaker-$n"}}?:"unknown"
                val timing="["+timestamp(row.startMs)+" – "+timestamp(row.endMs)+"] "+label
                val correction=if(index in value.originalTexts)" (corrected)" else ""
                if(format==TranscriptExportFormat.TXT){
                    put(timing+correction+"\n");put(row.text);put("\n\n")
                }else{
                    put("**"+timing+correction+"**\n\n")
                    for(line in row.text.lines()){put("> ");put(markdown(line));put("\n")}
                    put("\n")
                }
            }
        }
        guard();out.flush();guard()
    }
    internal fun markdown(text:String):String=buildString{
        for(ch in text){
            if(ch.code==96||ch in "\\*_{}[]<>()#+-.!|~&")append('\\')
            append(ch)
        }
    }
    private fun timestamp(ms:Long):String{
        val seconds=ms/1000
        return java.lang.String.format(java.util.Locale.ROOT,"%02d:%02d:%02d.%03d",seconds/3600,seconds/60%60,seconds%60,ms%1000)
    }
    internal fun quoted(out:Writer,text:String,guard:()->Unit){
        guard();out.write("\"")
        for((i,ch) in text.withIndex()){
            if(i%1024==0)guard()
            when(ch){
                '"'->out.write("\\\"")
                '\\'->out.write("\\\\")
                '\n'->out.write("\\n")
                '\r'->out.write("\\r")
                '\t'->out.write("\\t")
                else->if(ch.code<32||ch.isSurrogate())out.write("\\u"+ch.code.toString(16).padStart(4,'0'))else out.write(ch.code)
            }
        }
        out.write("\"")
    }
}
