// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.io.ByteArrayInputStream
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SpeakerLabelsTest {
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","0".repeat(64),1)
    private val segment=TranscriptSegment(1,10,"отчёт готов")
    @Test fun labelAndClear() {
        val original=LocalTranscript(model,listOf(segment))
        val labeled=SpeakerLabels.relabel(original,0,TaskSourceFingerprint.of(segment),2)
        assertEquals("speaker-2",labeled.segments.single().speaker)
        assertNull(original.segments.single().speaker)
        assertEquals(original,SpeakerLabels.relabel(labeled,0,TaskSourceFingerprint.of(labeled.segments.single()),null))
    }
    @Test fun invalidLabelAndStaleSourceRejected() {
        val text=LocalTranscript(model,listOf(segment))
        assertThrows(IllegalArgumentException::class.java){SpeakerLabels.relabel(text,0,TaskSourceFingerprint.of(segment),9)}
        assertThrows(IllegalArgumentException::class.java){SpeakerLabels.relabel(text,0,TaskSourceFingerprint.of(segment.copy(text="другое")),1)}
        assertNull(SpeakerLabels.number("speaker-01"))
    }
    @Test fun encryptedRoundTripSearchInvalidationAndLock() {
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        fun open()=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=open()
        val id=(a.import(AudioSource("call.mp3"){ByteArrayInputStream(byteArrayOf(1))}) as ImportResult.Added).recording.id
        a.saveTranscript(id,LocalTranscript(model,listOf(segment)))
        assertEquals(1,a.searchTranscripts("отчёт",TranscriptSearchFilter(unknownSpeakerOnly=true)).size)
        a.labelSpeaker(id,0,TaskSourceFingerprint.of(segment),1)
        assertTrue(a.searchTranscripts("отчёт",TranscriptSearchFilter(unknownSpeakerOnly=true)).isEmpty())
        assertEquals(1,a.searchTranscripts("отчёт",TranscriptSearchFilter(speakerNumber=1)).size)
        a.revoke()
        assertThrows(SecurityException::class.java){a.labelSpeaker(id,0,TaskSourceFingerprint.of(segment),2)}
        assertEquals("speaker-1",open().transcript(id)!!.segments.single().speaker)
    }
    @Test fun realVectorInterfaceClustersOrthogonalFixtures() {
        SpeakerClustering(dimension=2).use{c->
            assertEquals(1,c.assign(doubleArrayOf(1.0,0.0),100))
            assertEquals(2,c.assign(doubleArrayOf(0.0,1.0),100))
            assertEquals(1,c.assign(doubleArrayOf(0.99,0.01),100))
            assertNull(c.assign(doubleArrayOf(1.0,1.0),100))
        }
    }
    @Test fun lowQualityAndInvalidEmbeddingsAreUnknown() {
        val c=SpeakerClustering(dimension=2,maxSpeakers=1)
        assertNull(c.assign(doubleArrayOf(1.0,0.0),99))
        assertNull(c.assign(doubleArrayOf(Double.NaN,0.0),100))
        assertNull(c.assign(doubleArrayOf(0.0,0.0),100))
        assertNull(c.assign(doubleArrayOf(1.0),100))
        assertEquals(1,c.assign(doubleArrayOf(1.0,0.0),100))
        assertNull(c.assign(doubleArrayOf(0.0,1.0),100))
        c.close()
        assertThrows(IllegalStateException::class.java){c.assign(doubleArrayOf(1.0,0.0),100)}
    }
    @Test fun clustersDoNotIdentifyAcrossCalls() {
        SpeakerClustering(dimension=2).use{assertEquals(1,it.assign(doubleArrayOf(1.0,0.0),100))}
        SpeakerClustering(dimension=2).use{assertEquals(1,it.assign(doubleArrayOf(0.0,1.0),100))}
    }
}
