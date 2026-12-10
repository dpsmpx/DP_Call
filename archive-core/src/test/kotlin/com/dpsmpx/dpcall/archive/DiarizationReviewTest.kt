// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator

class DiarizationReviewTest {
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","0".repeat(64),1)
    private val segments=listOf(TranscriptSegment(1,10,"первый","speaker-1"),
        TranscriptSegment(11,20,"второй",null),TranscriptSegment(21,30,"третий","speaker-2"))
    private val raw=LocalTranscript(model,segments,DiarizationRun.from("a".repeat(64),segments))
    private fun edit(t:LocalTranscript,i:Int,n:Int?)=SpeakerLabels.relabel(t,i,TaskSourceFingerprint.of(t.segments[i]),n)
    private fun roundtrip(t:LocalTranscript):LocalTranscript {
        val bytes=ByteArrayOutputStream()
        TranscriptCodec.write(t,bytes)
        return TranscriptCodec.read(ByteArrayInputStream(bytes.toByteArray()))
    }
    @Test fun v1AndV2RoundTrip() {
        val legacy=LocalTranscript(model,segments)
        assertEquals(legacy,roundtrip(legacy))
        val reviewed=edit(edit(raw,0,1),1,2)
        assertEquals(reviewed,roundtrip(reviewed))
        assertEquals(raw.diarization!!.originalLabels,reviewed.diarization!!.originalLabels)
    }
    @Test fun reviewUnchangedAndCorrected() {
        val reviewed=edit(edit(raw,0,1),1,2)
        assertEquals(DiarizationSummary(3,2,3,2,1,2),DiarizationSummary.from(reviewed))
        assertEquals(listOf(2),SpeakerReview.indices(reviewed,SpeakerReviewFilter.UNREVIEWED))
        assertEquals(listOf(0,1),SpeakerReview.indices(reviewed,SpeakerReviewFilter.REVIEWED))
        assertEquals(listOf(1),SpeakerReview.indices(reviewed,SpeakerReviewFilter.CHANGED))
        assertEquals(emptyList<Int>(),SpeakerReview.indices(reviewed,SpeakerReviewFilter.UNKNOWN))
    }
    @Test fun correctionBackToOriginalRemainsReviewed() {
        val reviewed=edit(edit(raw,0,2),0,1)
        assertEquals(setOf(0),reviewed.diarization!!.reviewed)
        assertEquals(0,DiarizationSummary.from(reviewed).changed)
        assertEquals(listOf(1),SpeakerReview.indices(reviewed,SpeakerReviewFilter.UNKNOWN))
    }
    @Test fun legacyDoesNotInventProvenance() {
        val t=edit(LocalTranscript(model,segments),1,1)
        assertNull(t.diarization)
        assertEquals(0,DiarizationSummary.from(t).automaticallyLabeled)
        assertEquals(0,DiarizationSummary.from(t).reviewed)
    }
    @Test fun invalidProvenanceRejected() {
        assertThrows(IllegalArgumentException::class.java){DiarizationRun("wrong","algo",listOf(1))}
        assertThrows(IllegalArgumentException::class.java){DiarizationRun("a".repeat(64),"algo",listOf(9))}
        assertThrows(IllegalArgumentException::class.java){DiarizationRun("a".repeat(64),"algo",listOf(1),setOf(2))}
        assertThrows(IllegalArgumentException::class.java){raw.copy(segments=segments.dropLast(1))}
        assertThrows(IllegalArgumentException::class.java){raw.copy(segments=segments.map{it.copy(speaker=null)})}
    }
    @Test fun encryptedReviewPersistsAndRevokedCannotModify() {
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        fun open()=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=open()
        val id=(a.import(AudioSource("call.mp3"){ByteArrayInputStream(byteArrayOf(1))}) as ImportResult.Added).recording.id
        a.saveTranscript(id,raw)
        val edited=a.labelSpeaker(id,1,TaskSourceFingerprint.of(segments[1]),2)
        assertEquals(setOf(1),edited.diarization!!.reviewed)
        a.revoke()
        assertThrows(SecurityException::class.java){a.labelSpeaker(id,0,TaskSourceFingerprint.of(segments[0]),2)}
        assertEquals(edited,open().transcript(id))
    }
}
