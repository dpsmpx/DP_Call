// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class DecodedRangePcmTest{
    @get:Rule val folder=TemporaryFolder()
    private fun pcm(n:Int,first:Int=0)=ByteBuffer.allocate(n*2).order(ByteOrder.LITTLE_ENDIAN).apply{
        repeat(n){putShort((first+it).toShort())};flip()
    }
    private val range=AudioExportRange(10,20)
    @Test fun exactMonoCut(){
        val out=ByteArrayOutputStream()
        DecodedRangePcm(range,out).use{c->
            val source=pcm(240)
            c.accept(source,8000,1,0);assertTrue(c.complete)
            val r=c.finish();assertEquals(160L,r.bytes);assertEquals(8000,r.rate)
            assertArrayEquals(pcm(80,80).array(),out.toByteArray())
        }
    }
    @Test fun stereoFrames(){
        val out=ByteArrayOutputStream()
        DecodedRangePcm(range,out).use{c->
            c.accept(pcm(480),8000,2,0)
            val r=c.finish();assertEquals(320L,r.bytes)
            assertArrayEquals(pcm(160,160).array(),out.toByteArray())
        }
    }
    @Test fun multipleBuffers(){
        DecodedRangePcm(range).use{c->
            c.accept(pcm(80),8000,1,0);assertFalse(c.complete)
            c.accept(pcm(40),8000,1,10_000);assertFalse(c.complete)
            c.accept(pcm(40),8000,1,15_000);assertTrue(c.complete)
            assertEquals(160L,c.finish().bytes)
        }
    }
    @Test fun inwardRounding(){
        val out=ByteArrayOutputStream()
        DecodedRangePcm(AudioExportRange(1,2),out).use{c->
            c.accept(pcm(200),44100,1,0)
            assertEquals(86L,c.finish().bytes)
            assertArrayEquals(pcm(43,45).array(),out.toByteArray())
        }
    }
    @Test fun rejectsGap(){
        DecodedRangePcm(range).use{c->
            c.accept(pcm(40),8000,1,10_000)
            assertThrows(IllegalArgumentException::class.java){c.accept(pcm(40),8000,1,16_000)}
        }
    }
    @Test fun rejectsOverlap(){
        DecodedRangePcm(range).use{c->
            c.accept(pcm(40),8000,1,10_000)
            assertThrows(IllegalArgumentException::class.java){c.accept(pcm(40),8000,1,14_000)}
        }
    }
    @Test fun missingStartRejected(){
        DecodedRangePcm(range).use{c->
            assertThrows(IllegalArgumentException::class.java){c.accept(pcm(80),8000,1,11_000)}
        }
    }
    @Test fun missingEndRejected(){
        DecodedRangePcm(range).use{c->
            c.accept(pcm(40),8000,1,10_000)
            assertThrows(IllegalArgumentException::class.java){c.finish()}
        }
    }
    @Test fun formatChangeRejected(){
        DecodedRangePcm(range).use{c->
            c.accept(pcm(40),8000,1,10_000)
            assertThrows(IllegalArgumentException::class.java){c.accept(pcm(40),16000,1,15_000)}
        }
    }
    @Test fun limits(){
        assertThrows(IllegalArgumentException::class.java){DecodedRangePcm(AudioExportRange(0,7200001))}
        DecodedRangePcm(AudioExportRange(0,7200000)).use{c->
            assertThrows(IllegalArgumentException::class.java){c.accept(pcm(80),192000,2,0)}
        }
    }
    @Test fun malformedFrameRejected(){
        DecodedRangePcm(range).use{c->
            assertThrows(IllegalArgumentException::class.java){c.accept(ByteBuffer.allocate(3),8000,1,0)}
        }
    }
    @Test fun digestAndHeader(){
        fun run(first:Int)=DecodedRangePcm(range).use{c->c.accept(pcm(240,first),8000,1,0);c.finish()}
        val a=run(0);assertEquals(a,run(0));assertNotEquals(a,run(1))
        val h=ByteBuffer.wrap(a.wavHeader()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(160,h.getInt(40));assertEquals(8000,h.getInt(24))
    }
    @Test fun cancellation(){
        DecodedRangePcm(range,guard={throw CancellationException()}).use{c->
            assertThrows(CancellationException::class.java){c.accept(pcm(240),8000,1,0)}
        }
    }
    @Test fun handoffGuardAndNoWrongExporter(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),
            ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(a.import(AudioSource("fixture.mp3"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val plan=a.prepareDecodedRangeExport(record,range)
        assertTrue(plan.decodedAudio)
        assertEquals(3L,a.withDecodedRangeSource(plan){source,_->source.size})
        assertThrows(IllegalArgumentException::class.java){a.writeRangeExport(plan,{error("opened")})}
        a.revoke();assertThrows(SecurityException::class.java){a.withDecodedRangeSource(plan){_,_->error("opened")}}
    }
}
