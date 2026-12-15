// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

class SubtitleExportTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private fun transcript(vararg rows:TranscriptSegment)=LocalTranscript(model,rows.toList())
    private val row=TranscriptSegment(100,300,"Привет 😀")
    private fun export(format:TranscriptExportFormat,value:LocalTranscript=transcript(row)):String{
        val out=ByteArrayOutputStream();TranscriptExport.write(id,value,format,out);return out.toString("UTF-8")
    }
    @Test fun exactSrt(){
        assertEquals("1\n00:00:00,100 --> 00:00:00,300\nПривет 😀\n\n",export(TranscriptExportFormat.SRT))
    }
    @Test fun exactVtt(){
        assertEquals("WEBVTT\n\n00:00:00.100 --> 00:00:00.300\nПривет 😀\n\n",export(TranscriptExportFormat.VTT))
    }
    @Test fun longTimings(){
        val value=transcript(TranscriptSegment(3661001,3661999,"text"))
        assertTrue(export(TranscriptExportFormat.SRT,value).contains("01:01:01,001 --> 01:01:01,999"))
        assertTrue(export(TranscriptExportFormat.VTT,value).contains("01:01:01.001 --> 01:01:01.999"))
    }
    @Test fun overlapsAndOrderPreserved(){
        val value=transcript(row,TranscriptSegment(200,400,"second"))
        val result=export(TranscriptExportFormat.SRT,value)
        assertTrue(result.contains("\n2\n00:00:00,200 --> 00:00:00,400\nsecond"))
    }
    @Test fun markupAndArrowEscaped(){
        val value=transcript(row.copy(text="<b> & -->"))
        for(format in listOf(TranscriptExportFormat.SRT,TranscriptExportFormat.VTT)){
            val result=export(format,value)
            assertTrue(result.contains("&lt;b&gt; &amp; --&gt;"));assertFalse(result.contains("<b>"))
        }
    }
    @Test fun blankLinesCannotCreateCues(){
        val value=transcript(row.copy(text="one\r\n\r\n  \rsecond\n\nthird"))
        assertTrue(export(TranscriptExportFormat.VTT,value).contains("one\nsecond\nthird\n\n"))
    }
    @Test fun emptyTranscript(){
        assertEquals("",export(TranscriptExportFormat.SRT,transcript()))
        assertEquals("WEBVTT\n\n",export(TranscriptExportFormat.VTT,transcript()))
    }
    @Test fun zeroLengthRejectedBeforeOutput(){
        val out=ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java){
            TranscriptExport.write(id,transcript(row,row.copy(startMs=400,endMs=400)),TranscriptExportFormat.SRT,out)
        }
        assertEquals(0,out.size())
    }
    @Test fun controlsRejected(){
        assertThrows(IllegalArgumentException::class.java){
            export(TranscriptExportFormat.VTT,transcript(row.copy(text="a\u0000b")))
        }
    }
    @Test fun malformedUnicodeRejected(){
        assertThrows(IllegalArgumentException::class.java){
            export(TranscriptExportFormat.VTT,transcript(row.copy(text="a\uD800b")))
        }
    }
    @Test fun currentCorrectionOnly(){
        val edited=TranscriptCorrections.edit(transcript(row),0,TaskSourceFingerprint.of(row),"Исправлено")
        for(format in listOf(TranscriptExportFormat.SRT,TranscriptExportFormat.VTT)){
            val result=export(format,edited)
            assertTrue(result.contains("Исправлено"));assertFalse(result.contains("Привет"))
        }
    }
    @Test fun cancellationDuringValidation(){
        var checks=0
        assertThrows(CancellationException::class.java){
            SubtitleExport.validate(transcript(row)){if(++checks==2)throw CancellationException()}
        }
    }
    @Test fun cancellationDuringStreaming(){
        var checks=0
        assertThrows(CancellationException::class.java){
            SubtitleExport.write(transcript(row),TranscriptExportFormat.VTT,ByteArrayOutputStream()){
                if(++checks==7)throw CancellationException()
            }
        }
    }
    @Test fun authorizedCurrentAndRevokedExport(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),
            ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        archive.saveTranscript(record.id,transcript(row))
        val out=ByteArrayOutputStream();archive.exportTranscript(record.id,TranscriptExportFormat.VTT,out)
        assertTrue(out.toString("UTF-8").startsWith("WEBVTT\n"))
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.exportTranscript(record.id,TranscriptExportFormat.SRT,ByteArrayOutputStream())}
    }
}
