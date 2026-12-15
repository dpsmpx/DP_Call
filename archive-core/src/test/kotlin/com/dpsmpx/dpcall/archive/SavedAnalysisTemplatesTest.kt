// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

class SavedAnalysisTemplatesTest{
    @get:Rule val folder=TemporaryFolder()
    private val secret=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val kinds=setOf(NoteKind.PROMISE,NoteKind.DECISION)
    private fun draft(name:String="Договорённости")=AnalysisTemplateDraft(name,kinds)
    private fun create(name:String="Договорённости")=SavedAnalysisTemplates.update(emptyList(),null,draft(name)).single()
    private fun archive(root:Path)=AuthorizedArchive(EncryptedArchiveStore(root,secret),ArchiveSessionPolicy({0L}).apply{authenticated()})
    @Test fun createAndNoOp(){
        val row=create()
        assertEquals(kinds,row.kinds)
        assertEquals(listOf(row),SavedAnalysisTemplates.update(listOf(row),row,draft()))
    }
    @Test fun renameAndCategoryEdit(){
        val row=create()
        val next=SavedAnalysisTemplates.update(listOf(row),row,AnalysisTemplateDraft("Даты",setOf(NoteKind.DATE))).single()
        assertEquals(row.id,next.id);assertNotEquals(row.revision,next.revision);assertEquals(setOf(NoteKind.DATE),next.kinds)
    }
    @Test fun staleRevisionRejected(){
        val row=create();val next=SavedAnalysisTemplates.update(listOf(row),row,draft("new"))
        assertThrows(IllegalArgumentException::class.java){SavedAnalysisTemplates.update(next,row,draft("stale"))}
        assertThrows(IllegalArgumentException::class.java){SavedAnalysisTemplates.update(next,row,null)}
    }
    @Test fun deletionPreservesOthers(){
        val a=create("one");val b=create("two")
        assertEquals(listOf(b),SavedAnalysisTemplates.update(listOf(a,b),a,null))
        assertThrows(IllegalArgumentException::class.java){SavedAnalysisTemplates.update(emptyList(),null,null)}
    }
    @Test fun duplicateNamesRejected(){
        val row=create("Test")
        for(name in listOf("test","Ｔｅｓｔ"))assertThrows(IllegalArgumentException::class.java){
            SavedAnalysisTemplates.update(listOf(row),null,draft(name))
        }
    }
    @Test fun invalidNamesAndCategories(){
        for(name in listOf(""," a","a ","a\n","я".repeat(65),"a".repeat(129)))assertFalse(SavedAnalysisTemplates.validName(name))
        assertThrows(IllegalArgumentException::class.java){AnalysisTemplateDraft("name",emptySet())}
    }
    @Test fun immutableKinds(){
        val mutable=mutableSetOf(NoteKind.DATE);val draft=AnalysisTemplateDraft("dates",mutable)
        mutable.clear();assertEquals(setOf(NoteKind.DATE),draft.kinds)
    }
    @Test fun capacityAndDuplicateIds(){
        val full=List(SavedAnalysisTemplates.MAX_TEMPLATES){create("template-$it")}
        assertThrows(IllegalArgumentException::class.java){SavedAnalysisTemplates.update(full,null,draft())}
        assertThrows(IllegalArgumentException::class.java){SavedAnalysisTemplates.update(listOf(full[0],full[0]),null,draft())}
    }
    @Test fun strictCodecRoundtrip(){
        val rows=listOf(create("one"),create("two"))
        val out=ByteArrayOutputStream();SavedAnalysisTemplatesCodec.write(rows,out){}
        assertEquals(rows,SavedAnalysisTemplatesCodec.read(ByteArrayInputStream(out.toByteArray())){})
        assertThrows(Exception::class.java){SavedAnalysisTemplatesCodec.read(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1))){}}
    }
    @Test fun encryptedReopen(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val saved=a.updateAnalysisTemplate(null,draft("private fixture"))
        assertEquals(saved,archive(root).analysisTemplates())
        assertFalse(String(Files.readAllBytes(root.resolve("analysis-templates.enc")),Charsets.UTF_8).contains("private fixture"))
    }
    @Test fun cancelAndRevocation(){
        val a=archive(folder.newFolder().toPath())
        assertThrows(CancellationException::class.java){a.updateAnalysisTemplate(null,draft()){true}}
        a.revoke()
        assertThrows(SecurityException::class.java){a.analysisTemplates()}
        assertThrows(SecurityException::class.java){a.updateAnalysisTemplate(null,draft())}
    }
    @Test fun corruptFilePreserved(){
        val root=folder.newFolder().toPath();val a=archive(root)
        a.updateAnalysisTemplate(null,draft())
        val file=root.resolve("analysis-templates.enc")
        val bytes=Files.readAllBytes(file);bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte();Files.write(file,bytes)
        assertThrows(Exception::class.java){a.updateAnalysisTemplate(null,draft("new"))}
        assertArrayEquals(bytes,Files.readAllBytes(file))
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,secret)}
    }
    @Test fun backupRoundTrip(){
        val a=archive(folder.newFolder().toPath());val saved=a.updateAnalysisTemplate(null,draft())
        val password="backup-fixture-password".toCharArray()
        val bytes=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
        val parent=folder.newFolder().toPath();val staged=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,parent)
        try{
            ArchiveBackup.validateStaged(staged,password)
            val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
            val restored=try{AuthorizedArchive(EncryptedArchiveStore(staged.directory,SecretKeySpec(raw,"AES")),
                ArchiveSessionPolicy({0L}).apply{authenticated()})}finally{raw.fill(0)}
            assertEquals(saved,restored.analysisTemplates());restored.revoke()
        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
    }
    @Test fun missingLedgerAndAllowlist(){
        assertTrue(archive(folder.newFolder().toPath()).analysisTemplates().isEmpty())
        assertTrue(ArchiveBackup.allowed("analysis-templates.enc"))
        assertFalse(ArchiveBackup.allowed(".analysis-templates-temp.part"))
    }
}
