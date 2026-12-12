// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.*
import java.nio.file.Files
import java.nio.file.Path
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveBackupTransferTest{
    @get:Rule val folder=TemporaryFolder()
    private val password="backup-fixture-password".toCharArray()
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun archive(root:Path)=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
    private fun fixture(root:Path):AuthorizedArchive=archive(root).also{it.import(AudioSource("call.mp3"){ByteArrayInputStream(byteArrayOf(1,2,3))})}
    private fun bytes(a:AuthorizedArchive)=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
    private fun verify(input:InputStream)=ArchiveBackup.verify(input,password)
    @Test fun exactReadbackSucceeds(){
        val a=fixture(folder.newFolder().toPath());val out=ByteArrayOutputStream()
        var phase=false
        val report=ArchiveBackupTransfer.writeAndVerify({out},{ByteArrayInputStream(out.toByteArray())},
            {a.exportBackup(it,password)},::verify,onVerifying={phase=true})
        assertTrue(phase);assertEquals(2,report.files)
    }
    @Test fun validSubstitutionWithSameCountsFails(){
        val a=fixture(folder.newFolder().toPath())
        val stale=bytes(a)
        val out=ByteArrayOutputStream()
        val expected=verify(ByteArrayInputStream(stale))
        assertThrows(IOException::class.java){
            ArchiveBackupTransfer.writeAndVerify({out},{ByteArrayInputStream(stale)},
                {a.exportBackup(it,password).also{report->assertEquals(expected,report)}},::verify)
        }
    }
    @Test fun outputCloseFailureNeverOpensReadback(){
        val a=fixture(folder.newFolder().toPath())
        val out=object:ByteArrayOutputStream(){override fun close(){throw IOException("close")}}
        var opened=false
        assertThrows(IOException::class.java){
            ArchiveBackupTransfer.writeAndVerify({out},{opened=true;ByteArrayInputStream(out.toByteArray())},
                {a.exportBackup(it,password)},::verify)
        }
        assertFalse(opened)
    }
    @Test fun inputCloseFailureIsNotVerified(){
        val a=fixture(folder.newFolder().toPath());val out=ByteArrayOutputStream()
        assertThrows(IOException::class.java){
            ArchiveBackupTransfer.writeAndVerify({out},{
                object:ByteArrayInputStream(out.toByteArray()){override fun close(){throw IOException("close")}}
            },{a.exportBackup(it,password)},::verify)
        }
    }
    @Test fun cancellationBeforeReadbackNeverOpensInput(){
        val a=fixture(folder.newFolder().toPath());val out=ByteArrayOutputStream()
        var cancelled=false;var opened=false
        assertThrows(java.util.concurrent.CancellationException::class.java){
            ArchiveBackupTransfer.writeAndVerify({out},{opened=true;ByteArrayInputStream(out.toByteArray())},
                {a.exportBackup(it,password)},::verify,
                guard={if(cancelled)throw java.util.concurrent.CancellationException()},
                onVerifying={cancelled=true})
        }
        assertFalse(opened)
    }
    @Test fun stageSourceCloseFailureRemovesOnlyNewStaging(){
        val a=fixture(folder.newFolder().toPath());val backup=bytes(a)
        val parent=folder.newFolder().toPath();val existing=Files.createDirectory(parent.resolve("existing"))
        assertThrows(IOException::class.java){
            ArchiveBackupTransfer.stageFrom({
                object:ByteArrayInputStream(backup){override fun close(){throw IOException("close")}}
            },password,parent)
        }
        assertEquals(listOf(existing),Files.newDirectoryStream(parent).use{it.toList()})
    }
    @Test fun deepVerificationDoesNotActivateOrModifyExisting(){
        val a=fixture(folder.newFolder().toPath());val backup=bytes(a)
        val parent=folder.newFolder().toPath()
        val original=Files.createDirectory(parent.resolve("records"))
        val staged=ArchiveBackupTransfer.stageFrom({ByteArrayInputStream(backup)},password,parent)
        ArchiveBackup.validateStaged(staged,password)
        assertEquals(parent,ArchiveGenerationLayout(parent).activeDirectory())
        ArchiveGenerationLayout.discardStaging(parent,staged.directory)
        assertTrue(Files.isDirectory(original))
        assertEquals(listOf(original),Files.newDirectoryStream(parent).use{it.toList()})
    }
    @Test fun validOuterContainerDoesNotCertifyCorruptedInnerAudio(){
        val root=folder.newFolder().toPath();val a=fixture(root)
        val id=a.list().single().id
        val audio=root.resolve("$id/audio.enc")
        val data=Files.readAllBytes(audio);data[25]=(data[25].toInt() xor 1).toByte();Files.write(audio,data)
        val backup=bytes(a)
        assertEquals(2,verify(ByteArrayInputStream(backup)).files)
        val parent=folder.newFolder().toPath()
        val staged=ArchiveBackupTransfer.stageFrom({ByteArrayInputStream(backup)},password,parent)
        try{assertThrows(Exception::class.java){ArchiveBackup.validateStaged(staged,password)}}
        finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
        assertArrayEquals(data,Files.readAllBytes(audio))
    }
}
