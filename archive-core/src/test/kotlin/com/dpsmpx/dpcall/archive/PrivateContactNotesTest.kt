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

class PrivateContactNotesTest{
    @get:Rule val folder=TemporaryFolder()
    private val secret=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val code="A".repeat(52)
    private val scope=HistoryContactScope.create(code,listOf("9001","9002"))!!
    private val peer=PrivateContactNoteKey(ContactNoteKind.PEER,code)
    private val number=PrivateContactNoteKey(ContactNoteKind.NUMBER,"9001")
    private val other=PrivateContactNoteKey(ContactNoteKind.NUMBER,"9003")
    private fun archive(root:Path)=AuthorizedArchive(EncryptedArchiveStore(root,secret),ArchiveSessionPolicy({0L}).apply{authenticated()})
    private fun note(key:PrivateContactNoteKey=peer,text:String="Личная заметка")=PrivateContactNote(key,text,UUID.randomUUID())
    @Test fun exactScopeAndStableKeys(){
        assertEquals(listOf(peer,number,PrivateContactNoteKey(ContactNoteKind.NUMBER,"9002")),scope.noteKeys())
        assertFalse(scope.allowsNote(other));assertTrue(scope.allowsNote(peer))
    }
    @Test fun malformedKeysRejected(){
        for(v in listOf("*100#","9 001","", "tel:9001"))assertThrows(IllegalArgumentException::class.java){PrivateContactNoteKey(ContactNoteKind.NUMBER,v)}
        assertThrows(IllegalArgumentException::class.java){PrivateContactNoteKey(ContactNoteKind.PEER,code.lowercase())}
    }
    @Test fun boundedTextAndControls(){
        assertTrue(PrivateContactNotes.validText("Привет\nмир\t!"))
        for(v in listOf(" ","a".repeat(4097),"я".repeat(2049),"a\u0000b","\uD800"))assertFalse(PrivateContactNotes.validText(v))
    }
    @Test fun addEditAndNoOp(){
        val rows=PrivateContactNotes.update(emptyList(),peer,null,"first")
        val first=rows.single()
        assertEquals(rows,PrivateContactNotes.update(rows,peer,first,"first"))
        val next=PrivateContactNotes.update(rows,peer,first,"second").single()
        assertEquals("second",next.text);assertNotEquals(first.revision,next.revision)
    }
    @Test fun staleRevisionRejected(){
        val old=note();val current=old.copy(revision=UUID.randomUUID())
        assertThrows(IllegalArgumentException::class.java){PrivateContactNotes.update(listOf(current),peer,old,"new")}
        assertThrows(IllegalArgumentException::class.java){PrivateContactNotes.update(listOf(current),peer,null,"new")}
    }
    @Test fun explicitDeletePreservesOtherNotes(){
        val a=note();val b=note(number)
        assertEquals(listOf(b),PrivateContactNotes.update(listOf(a,b),peer,a,null))
        assertThrows(IllegalArgumentException::class.java){PrivateContactNotes.update(emptyList(),peer,null,null)}
    }
    @Test fun duplicateKeysAndCapacityRejected(){
        val a=note()
        assertThrows(IllegalArgumentException::class.java){PrivateContactNotes.update(listOf(a,a),peer,a,"new")}
        val full=List(PrivateContactNotes.MAX_NOTES){note(PrivateContactNoteKey(ContactNoteKind.NUMBER,(10000+it).toString()))}
        assertThrows(IllegalArgumentException::class.java){PrivateContactNotes.update(full,peer,null,"new")}
    }
    @Test fun codecRoundTripAndTrailingBytes(){
        val rows=listOf(note(),note(number))
        val out=ByteArrayOutputStream();PrivateContactNotesCodec.write(rows,out){}
        assertEquals(rows,PrivateContactNotesCodec.read(ByteArrayInputStream(out.toByteArray())){})
        assertThrows(Exception::class.java){PrivateContactNotesCodec.read(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1))){}}
    }
    @Test fun encryptedReopenAndScopeIsolation(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val saved=a.updateContactNote(scope,peer,null,"private fixture")
        val phoneScope=HistoryContactScope.create(null,listOf("9003"))!!
        a.updateContactNote(phoneScope,other,null,"other fixture")
        assertEquals(saved,archive(root).contactNotes(scope))
        assertFalse(String(Files.readAllBytes(root.resolve("contact-notes.enc")),Charsets.UTF_8).contains("private fixture"))
        assertThrows(IllegalArgumentException::class.java){a.updateContactNote(scope,other,null,"bad")}
    }
    @Test fun lockAndCancellationRejectWrites(){
        val a=archive(folder.newFolder().toPath())
        assertThrows(CancellationException::class.java){a.updateContactNote(scope,peer,null,"new"){true}}
        a.revoke()
        assertThrows(SecurityException::class.java){a.contactNotes(scope)}
        assertThrows(SecurityException::class.java){a.updateContactNote(scope,peer,null,"new")}
    }
    @Test fun staleAndCorruptFileNotOverwritten(){
        val root=folder.newFolder().toPath();val a=archive(root)
        a.updateContactNote(scope,peer,null,"first")
        val file=root.resolve("contact-notes.enc");val original=Files.readAllBytes(file)
        assertThrows(IllegalArgumentException::class.java){a.updateContactNote(scope,peer,null,"stale")}
        assertArrayEquals(original,Files.readAllBytes(file))
        val damaged=original.copyOf();damaged[damaged.lastIndex]=(damaged.last().toInt() xor 1).toByte();Files.write(file,damaged)
        assertThrows(Exception::class.java){a.updateContactNote(scope,peer,null,"bad")}
        assertArrayEquals(damaged,Files.readAllBytes(file))
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,secret)}
    }
    @Test fun backupDeepRestorePreservesNotes(){
        val a=archive(folder.newFolder().toPath())
        val saved=a.updateContactNote(scope,number,null,"Личная заметка")
        val password="backup-fixture-password".toCharArray()
        val bytes=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
        val parent=folder.newFolder().toPath()
        val staged=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,parent)
        try{
            ArchiveBackup.validateStaged(staged,password)
            val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
            val restored=try{AuthorizedArchive(EncryptedArchiveStore(staged.directory,SecretKeySpec(raw,"AES")),ArchiveSessionPolicy({0L}).apply{authenticated()})}finally{raw.fill(0)}
            assertEquals(saved,restored.contactNotes(scope));restored.revoke()
        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
    }
    @Test fun missingLedgerAndBackupAllowlist(){
        val a=archive(folder.newFolder().toPath())
        assertTrue(a.contactNotes(scope).isEmpty())
        assertTrue(ArchiveBackup.allowed("contact-notes.enc"))
        assertFalse(ArchiveBackup.allowed(".contact-notes-temp.part"))
    }
    @Test fun sameIdentifierDoesNotFollowGroup(){
        val original=note(number)
        val changed=HistoryContactScope.create(code,listOf("9002"))!!
        assertFalse(changed.allowsNote(original.key));assertTrue(scope.allowsNote(original.key))
    }
}
