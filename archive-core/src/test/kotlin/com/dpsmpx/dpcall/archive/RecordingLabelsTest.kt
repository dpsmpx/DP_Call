// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class RecordingLabelsTest{
    @get:Rule val folder=TemporaryFolder()
    private val record=ArchiveRecording(UUID.randomUUID(),"original.wav",100,"a".repeat(64),100,null)
    private val draft=RecordingLabelDraft("Договор",listOf("работа","Декабрь"))
    private fun rows()=RecordingLabels.update(emptyList(),record,null,draft)
    @Test fun createAndNoOp(){
        val rows=rows();assertEquals(draft,rows.single().draft)
        assertEquals(rows,RecordingLabels.update(rows,record,rows.single(),draft))
    }
    @Test fun revisionAndStale(){
        val old=rows();val next=RecordingLabels.update(old,record,old.single(),RecordingLabelDraft("New",emptyList()))
        assertNotEquals(old.single().revision,next.single().revision)
        assertThrows(IllegalArgumentException::class.java){RecordingLabels.update(next,record,old.single(),null)}
    }
    @Test fun noSilentReplacement(){assertThrows(IllegalArgumentException::class.java){RecordingLabels.update(rows(),record,null,draft)}}
    @Test fun delete(){
        val rows=rows();assertTrue(RecordingLabels.update(rows,record,rows.single(),null).isEmpty())
    }
    @Test fun identity(){
        val rows=rows();val changed=record.copy(sha256="b".repeat(64))
        assertThrows(IllegalArgumentException::class.java){RecordingLabels.forRecord(rows,changed)}
        assertTrue(RecordingLabels.current(rows,listOf(changed)).isEmpty())
    }
    @Test fun duplicateCatalogRejected(){assertTrue(RecordingLabels.current(rows(),listOf(record,record)).isEmpty())}
    @Test fun tagsOnly(){assertTrue(RecordingLabels.validDraft("",listOf("tag")));assertFalse(RecordingLabels.validDraft("",emptyList()))}
    @Test fun normalizedDuplicates(){
        assertFalse(RecordingLabels.validDraft("x",listOf("WORK","work")))
        assertFalse(RecordingLabels.validDraft("x",listOf("Ａ","A")))
    }
    @Test fun limitsAndUnicode(){
        assertFalse(RecordingLabels.validDraft("я".repeat(129),emptyList()))
        assertFalse(RecordingLabels.validDraft("x",List(13){it.toString()}))
        assertFalse(RecordingLabels.validDraft("x",listOf("я".repeat(33))))
        assertFalse(RecordingLabels.validDraft("x\n",emptyList()))
    }
    @Test fun immutableTags(){
        val tags=mutableListOf("first");val d=RecordingLabelDraft("",tags);tags.clear()
        assertEquals(listOf("first"),d.tags)
    }
    @Test fun titleTagAndFilenameSearch(){
        val other=record.copy(id=UUID.randomUUID(),displayName="other.wav")
        val records=listOf(record,other)
        assertEquals(listOf(record),RecordingLabels.filter(records,rows(),"договор"))
        assertEquals(listOf(record),RecordingLabels.filter(records,rows(),"ДЕКАБРЬ"))
        assertEquals(listOf(record),RecordingLabels.filter(records,rows(),"original"))
        assertEquals(listOf(other),RecordingLabels.filter(records,rows(),"other"))
    }
    @Test fun codecRoundtripAndTrailing(){
        val rows=rows();val out=ByteArrayOutputStream();RecordingLabelCodec.write(rows,out){}
        assertEquals(rows,RecordingLabelCodec.read(ByteArrayInputStream(out.toByteArray())){})
        assertThrows(IllegalArgumentException::class.java){RecordingLabelCodec.read(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1))){}}
    }
    @Test fun cancellation(){
        assertThrows(CancellationException::class.java){RecordingLabels.current(rows(),listOf(record)){throw CancellationException()}}
    }
    @Test fun encryptedPersistenceAndRevocation(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val root=folder.newFolder().toPath()
        fun archive()=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=archive();val rec=(a.import(AudioSource("test.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val label=a.updateRecordingLabel(rec,null,draft)
        assertEquals(label,archive().recordingLabel(rec))
        assertEquals(listOf(label),a.recordingLabels())
        assertFalse(String(Files.readAllBytes(root.resolve("recording-labels.enc")),Charsets.UTF_8).contains(draft.title))
        a.revoke();assertThrows(SecurityException::class.java){a.recordingLabels()}
    }
}
