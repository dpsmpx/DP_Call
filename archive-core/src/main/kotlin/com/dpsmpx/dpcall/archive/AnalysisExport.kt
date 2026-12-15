// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.util.UUID

/** Handoff after locking: identifiers and digest only, never the report/quotes. */
class AnalysisExportPlan internal constructor(val recordingId:UUID,val template:ConversationAnalysisTemplate,
    val format:TranscriptExportFormat,internal val digest:String)

object AnalysisExport{
    const val MAX_BYTES=4*1024*1024
    private const val MAX_NOTES=160
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){ "%02x".format(it.toInt() and 255) }

    fun prepare(report:ConversationNotes,template:ConversationAnalysisTemplate,format:TranscriptExportFormat,
        guard:()->Unit={}):AnalysisExportPlan{
        val bytes=encode(report,template,format,guard)
        try{
            guard()
            return AnalysisExportPlan(report.recordingId,template,format,digest(bytes)).also{guard()}
        }finally{bytes.fill(0)}
    }

    fun resolve(plan:AnalysisExportPlan,current:ConversationNotes,guard:()->Unit={}):ByteArray{
        require(plan.recordingId==current.recordingId)
        val bytes=encode(current,plan.template,plan.format,guard)
        try{
            guard()
            require(digest(bytes)==plan.digest){"Analysis changed"}
            guard()
            return bytes
        }catch(e:Throwable){bytes.fill(0);throw e}
    }

    internal fun encode(report:ConversationNotes,template:ConversationAnalysisTemplate,format:TranscriptExportFormat,
        guard:()->Unit={}):ByteArray{
        guard()
        require(format in TranscriptExportFormat.analysisFormats)
        require(report.notes.size<=MAX_NOTES&&report.totalSegments>=0&&report.scannedSegments>=0&&
            report.skippedLong>=0&&report.scannedSegments.toLong()+report.skippedLong<=report.totalSegments)
        val buffer=ByteArrayOutputStream()
        val out=OutputStreamWriter(buffer,Charsets.UTF_8).buffered(8192)
        fun put(value:String){guard();out.write(value)}
        fun quoted(value:String)=TranscriptExport.quoted(out,value,guard)
        val categories=template.kinds.sortedBy{it.name}
        val json=format==TranscriptExportFormat.JSON
        val md=format==TranscriptExportFormat.MARKDOWN
        if(json){
            put("{\"schema\":1,\"kind\":\"analysis_candidates\",\"recordingId\":\""+report.recordingId+"\",\"categories\":[")
            categories.forEachIndexed{i,kind->if(i>0)put(",");quoted(kind.name)}
            put("],\"totalSegments\":"+report.totalSegments+",\"scannedSegments\":"+report.scannedSegments+
                ",\"skippedLong\":"+report.skippedLong+",\"limited\":"+report.limited+",\"notes\":[")
        }else{
            put(if(md)"# DP Call analysis candidates\n\n" else "DP Call analysis candidates\n\n")
            put("Not verified facts. / Не проверенные факты.\n")
            put("Recording ID: "+report.recordingId+"\nCategories: "+categories.joinToString(","){it.name}+"\n")
            put("Scanned: "+report.scannedSegments+"/"+report.totalSegments+"; skippedLong: "+report.skippedLong+
                "; limited: "+report.limited+"\n\n")
        }
        report.notes.forEachIndexed{i,n->
            guard()
            val q=n.evidence
            require(n.kind in template.kinds&&q.index in 0 until report.totalSegments&&q.startMs>=0&&q.endMs>=q.startMs&&
                q.quote.length<=RussianConversationNotes.MAX_QUOTE_CHARS&&q.fingerprint.length==64&&
                q.fingerprint.all{it in "0123456789abcdef"}&&(n.keyword?.length?:0)<=128)
            if(json){
                if(i>0)put(",")
                put("{\"category\":");quoted(n.kind.name);put(",\"literal\":")
                if(n.keyword==null)put("null")else quoted(n.keyword)
                put(",\"source\":{\"segmentIndex\":"+q.index+",\"startMs\":"+q.startMs+",\"endMs\":"+q.endMs+",\"fingerprint\":")
                quoted(q.fingerprint);put(",\"quote\":");quoted(q.quote);put("}}")
            }else{
                put((if(md)"## " else "")+n.kind.name+"\n")
                n.keyword?.let{put("Literal: "+(if(md)TranscriptExport.markdown(it)else it)+"\n")}
                put("Source: "+report.recordingId+" / segment "+q.index+" / "+q.startMs+"–"+q.endMs+" ms\n")
                put("Fingerprint: "+q.fingerprint+"\n")
                if(md)for(line in q.quote.lines()){put("> ");put(TranscriptExport.markdown(line));put("\n")}
                else put(q.quote+"\n")
                put("\n")
            }
            out.flush();require(buffer.size()<=MAX_BYTES)
        }
        if(json)put("]}\n")
        guard();out.flush();require(buffer.size()<=MAX_BYTES);guard()
        return buffer.toByteArray()
    }
}
