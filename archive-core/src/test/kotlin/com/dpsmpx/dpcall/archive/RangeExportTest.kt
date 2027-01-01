// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

class RangeExportTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private val value=LocalTranscript(model,listOf(TranscriptSegment(0,100,"before"),
        TranscriptSegment(100,200,"inside"),TranscriptSegment(200,300,"after")))
    private val range=AudioExportRange(100,200)
    private fun wav(rate:Int=8000,channels:Int=1):ByteArray{
        val frames=rate/10;val n=frames*channels*2
        return ByteBuffer.allocate(44+n).order(ByteOrder.LITTLE_ENDIAN).apply{
            put("RIFF".toByteArray());putInt(36+n);put("WAVEfmt ".toByteArray());putInt(16)
            putShort(1);putShort(channels.toShort());putInt(rate);putInt(rate*channels*2)
            putShort((channels*2).toShort());putShort(16);put("data".toByteArray());putInt(n)
            repeat(frames){i->repeat(channels){putShort(i.toShort())}}
        }.array()
    }
    private fun source(bytes:ByteArray)=object:SeekableAudio{
        override val size=bytes.size.toLong()
        override fun readAt(position:Long,destination:ByteArray,offset:Int,length:Int):Int{
            if(position>=size)return -1
            val n=minOf(19,length,(size-position).toInt())
            bytes.copyInto(destination,offset,position.toInt(),position.toInt()+n);return n
        }
        override fun close(){}
    }
    @Test fun exactContainedOnly(){assertEquals(listOf(value.segments[1]),RangeTranscriptExport.select(value,range).segments)}
    @Test fun noPartialText(){assertThrows(IllegalArgumentException::class.java){RangeTranscriptExport.select(value,AudioExportRange(110,190))}}
    @Test fun preservesOriginalTimecodes(){
        val out=ByteArrayOutputStream()
        RangeTranscriptExport.write(id,value,range,TranscriptExportFormat.JSON,out)
        val s=out.toString("UTF-8")
        assertTrue(s.contains("\"startMs\":100"));assertTrue(s.contains("inside"));assertFalse(s.contains("before"));assertFalse(s.contains("after"))
    }
    @Test fun allTextFormats(){
        for(f in TranscriptExportFormat.transcriptFormats){
            val out=ByteArrayOutputStream();RangeTranscriptExport.write(id,value,range,f,out)
            assertTrue(out.toString("UTF-8").contains("inside"))
        }
    }
    @Test fun correctedOnly(){
        val edited=TranscriptCorrections.edit(value,1,TaskSourceFingerprint.of(value.segments[1]),"corrected")
        val out=ByteArrayOutputStream();RangeTranscriptExport.write(id,edited,range,TranscriptExportFormat.JSON,out)
        assertTrue(out.toString("UTF-8").contains("\"corrected\":true"));assertFalse(out.toString("UTF-8").contains("inside"))
    }
    @Test fun invalidRange(){assertThrows(IllegalArgumentException::class.java){AudioExportRange(2,2)};assertThrows(IllegalArgumentException::class.java){AudioExportRange(-1,1)}}
    @Test fun digestChangesOnEdit(){
        val edited=TranscriptCorrections.edit(value,1,TaskSourceFingerprint.of(value.segments[1]),"different")
        assertNotEquals(RangeTranscriptExport.digest(id,value,range,TranscriptExportFormat.TXT),RangeTranscriptExport.digest(id,edited,range,TranscriptExportFormat.TXT))
    }
    @Test fun wavExactBytes(){
        val bytes=wav();val s=source(bytes);val out=ByteArrayOutputStream()
        WaveRangeExport.write(s,WaveRangeExport.plan(s,AudioExportRange(10,20)),out)
        assertArrayEquals(bytes.copyOfRange(44+160,44+320),out.toByteArray().copyOfRange(44,out.size()))
        assertEquals(10L,PcmWav.layout(source(out.toByteArray()), Long.MAX_VALUE) {}.run { dataSize / align * 1000 / rate })
    }
    @Test fun inwardRounding(){
        val bytes=wav(44100);val s=source(bytes);val out=ByteArrayOutputStream()
        WaveRangeExport.write(s,WaveRangeExport.plan(s,AudioExportRange(1,2)),out)
        assertArrayEquals(bytes.copyOfRange(44+45*2,44+88*2),out.toByteArray().copyOfRange(44,out.size()))
    }
    @Test fun stereoAlignment(){
        val s=source(wav(channels=2));val out=ByteArrayOutputStream()
        WaveRangeExport.write(s,WaveRangeExport.plan(s,AudioExportRange(10,20)),out)
        assertEquals(44+320,out.size())
    }
    @Test fun beyondSourceRejected(){assertThrows(IllegalArgumentException::class.java){WaveRangeExport.plan(source(wav()),AudioExportRange(0,101))}}
    @Test fun malformedWavRejected(){assertThrows(Exception::class.java){WaveRangeExport.plan(source(wav().copyOf(45)),AudioExportRange(0,1))}}
    @Test fun cancellation(){assertThrows(CancellationException::class.java){WaveRangeExport.plan(source(wav()),AudioExportRange(1,2)){throw CancellationException()}}}
    @Test fun reauthAndStaleTranscriptBeforeOpen(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val root=folder.newFolder().toPath()
        fun archive()=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=archive();val record=(a.import(AudioSource("test.wav"){ByteArrayInputStream(wav())}) as ImportResult.Added).recording
        a.saveTranscript(record.id,value);val plan=a.prepareRangeExport(record,range,TranscriptExportFormat.TXT)
        a.revoke();assertThrows(SecurityException::class.java){a.writeRangeExport(plan,{error("opened")})}
        val next=archive();val out=ByteArrayOutputStream();next.writeRangeExport(plan,{out})
        assertTrue(out.toString("UTF-8").contains("inside"))
        next.correctTranscript(record.id,1,TaskSourceFingerprint.of(value.segments[1]),"changed")
        assertThrows(IllegalArgumentException::class.java){next.writeRangeExport(plan,{error("opened")})}
    }
    @Test fun authenticatedAudioCut(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(a.import(AudioSource("test.wav"){ByteArrayInputStream(wav())}) as ImportResult.Added).recording
        val plan=a.prepareRangeExport(record,AudioExportRange(10,20),TranscriptExportFormat.WAV)
        val out=ByteArrayOutputStream();a.writeRangeExport(plan,{out})
        assertEquals(10L,PcmWav.layout(source(out.toByteArray()), Long.MAX_VALUE) {}.run { dataSize / align * 1000 / rate })
    }
}
