// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.file.Files
import java.nio.file.Path
import java.io.ByteArrayInputStream
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveGenerationLayoutTest{
    @get:Rule val folder=TemporaryFolder()
    private fun stage(base:Path)=Files.createTempDirectory(base,".backup-restore-")
    private fun envelope()=ByteArray(61).apply{this[0]=1}
    @Test fun preservesLegacyAndSwitchesPair(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),byteArrayOf(7))
        val s=stage(base);Files.write(s.resolve("fixture"),byteArrayOf(9))
        val next=layout.activate(s,base,envelope())
        assertEquals(next,layout.activeDirectory())
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(base.resolve("key-envelope")))
        assertArrayEquals(byteArrayOf(9),Files.readAllBytes(next.resolve("records/fixture")))
        assertArrayEquals(envelope(),Files.readAllBytes(next.resolve("key-envelope")))
    }
    @Test fun failureBeforePointerPreservesOld(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        val s=stage(base);var checks=0
        assertThrows(IllegalStateException::class.java){layout.activate(s,base,envelope()){if(++checks==3)error("interrupt")}}
        assertEquals(base,layout.activeDirectory())
    }
    @Test fun staleExpectedCannotSwitch(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        val next=layout.activate(stage(base),base,envelope())
        val second=stage(base)
        assertThrows(IllegalStateException::class.java){layout.activate(second,base,envelope())}
        assertEquals(next,layout.activeDirectory());assertTrue(Files.exists(second))
    }
    @Test fun invalidPointerFailsClosed(){
        val base=folder.newFolder().toPath()
        Files.write(base.resolve("active-generation"),"../records".toByteArray())
        assertThrows(Exception::class.java){ArchiveGenerationLayout(base).activeDirectory()}
    }
    @Test fun stagingCleanupCannotRemoveLive(){
        val base=folder.newFolder().toPath();val s=stage(base)
        ArchiveGenerationLayout.discardStaging(base,s)
        assertFalse(Files.exists(s))
        assertThrows(IllegalArgumentException::class.java){ArchiveGenerationLayout.discardStaging(base,base)}
    }
    @Test fun switchToOriginalAndBackKeepsBothGenerations(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val next=layout.activate(stage(base),base,envelope())
        val saved=layout.inventory()
        assertEquals(2,saved.generations.size)
        val id=saved.generations.single{it.active}.id
        layout.switchTo(ArchiveGenerationLayout.LEGACY,next){assertEquals(base,it)}
        assertEquals(base,layout.activeDirectory())
        layout.switchTo(id,base){assertEquals(next,it)}
        assertEquals(next,layout.activeDirectory())
        assertTrue(Files.exists(base.resolve("records")))
    }
    @Test fun rejectedTargetValidationLeavesPointerUnchanged(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val next=layout.activate(stage(base),base,envelope())
        assertThrows(IllegalStateException::class.java){
            layout.switchTo(ArchiveGenerationLayout.LEGACY,next){error("wrong key")}
        }
        assertEquals(next,layout.activeDirectory())
    }
    @Test fun incompleteGenerationIsCountedButNotSelectable(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        val id=java.util.UUID.randomUUID().toString()
        Files.createDirectory(base.resolve("generation-$id"))
        assertEquals(1,layout.inventory().incomplete)
        assertThrows(Exception::class.java){layout.target(id)}
    }
    @Test fun switchRejectsPathAndStaleExpected(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val next=layout.activate(stage(base),base,envelope())
        assertThrows(IllegalArgumentException::class.java){layout.target("../records")}
        assertThrows(IllegalStateException::class.java){layout.switchTo(ArchiveGenerationLayout.LEGACY,base){}}
        assertEquals(next,layout.activeDirectory())
    }
    @Test fun validatesFinalizedPcmAndRejectsTamper(){
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val p=PendingRecordings(root.resolve(".p2p-recordings"),key)
        val id=p.prepare({}, {true},{0L}).use{
            it.append(PcmFrame(PcmDirection.LOCAL,0,16000,1,160,320),ByteArray(320){42});it.finish(0)
        }
        ArchiveRestoreValidation.validate(root,key)
        val file=root.resolve(".p2p-recordings/$id/$id.pcm.enc")
        val bytes=Files.readAllBytes(file);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(file,bytes)
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,key)}
    }
    @Test fun incompleteFinalizedJournalFailsValidation(){
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        Files.createDirectories(root.resolve(".p2p-recordings/${java.util.UUID.randomUUID()}"))
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,key)}
    }
    @Test fun emergencyRecoveryPreservesInvalidPointerExactly(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val broken=byteArrayOf(1,2,3)
        Files.write(base.resolve("active-generation"),broken)
        val plan=layout.recoveryInventory()
        assertTrue(plan.pointerInvalid)
        assertFalse(plan.inventory.generations.single().active)
        layout.recoverTo(ArchiveGenerationLayout.LEGACY,plan){assertEquals(base,it)}
        assertEquals(base,layout.activeDirectory())
        Files.newDirectoryStream(base,"active-pointer-recovery-*.bak").use{
            assertArrayEquals(broken,Files.readAllBytes(it.single()))
        }
    }
    @Test fun staleRecoveryInventoryCannotOverwritePointer(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val pointer=base.resolve("active-generation")
        Files.write(pointer,byteArrayOf(1));val plan=layout.recoveryInventory()
        Files.write(pointer,byteArrayOf(2))
        assertThrows(IllegalStateException::class.java){layout.recoverTo(ArchiveGenerationLayout.LEGACY,plan){}}
        assertArrayEquals(byteArrayOf(2),Files.readAllBytes(pointer))
    }
    @Test fun failedRecoveryAuthenticationNeverChangesPointer(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val p=base.resolve("active-generation");Files.write(p,byteArrayOf(7))
        val plan=layout.recoveryInventory()
        assertThrows(SecurityException::class.java){layout.recoverTo(ArchiveGenerationLayout.LEGACY,plan){throw SecurityException()}}
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(p))
    }
    @Test fun emergencyRecoveryCanSelectInactiveLegacyWithValidPointer(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val next=layout.activate(stage(base),base,envelope())
        val plan=layout.recoveryInventory();assertFalse(plan.pointerInvalid)
        layout.recoverTo(ArchiveGenerationLayout.LEGACY,plan){}
        assertEquals(base,layout.activeDirectory());assertTrue(Files.exists(next.resolve("records")))
    }
    @Test fun oversizedPointerIsNotSilentlyReplaced(){
        val base=folder.newFolder().toPath()
        val p=base.resolve("active-generation");Files.write(p,ByteArray(4097))
        assertThrows(Exception::class.java){ArchiveGenerationLayout(base).recoveryInventory()}
        assertEquals(4097L,Files.size(p))
    }
    @Test fun totalStorageCountsAllGenerationsAndStaging(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("records/audio.enc"),ByteArray(3))
        Files.write(base.resolve("key-envelope"),envelope())
        val s=stage(base);Files.write(s.resolve("fixture"),ByteArray(5))
        layout.activate(s,base,envelope())
        Files.write(stage(base).resolve("temporary"),ByteArray(7))
        assertEquals(3L+61+5+61+36+7,layout.totalStorage().archiveBytes)
    }
    @Test fun recoveryCancellationNeverChangesPointer(){
        val base=folder.newFolder().toPath();val layout=ArchiveGenerationLayout(base)
        Files.createDirectory(base.resolve("records"));Files.write(base.resolve("key-envelope"),envelope())
        val p=base.resolve("active-generation");Files.write(p,byteArrayOf(4))
        val plan=layout.recoveryInventory()
        var checks=0
        assertThrows(java.util.concurrent.CancellationException::class.java){
            layout.recoverTo(ArchiveGenerationLayout.LEGACY,plan,{if(++checks>=2)throw java.util.concurrent.CancellationException()}){}
        }
        assertArrayEquals(byteArrayOf(4),Files.readAllBytes(p))
    }
    @Test fun validationRejectsDamagedAudio(){
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val store=EncryptedArchiveStore(root,key)
        val id=(store.import(AudioSource("a.mp3"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording.id
        ArchiveRestoreValidation.validate(root,key)
        val p=root.resolve(id.toString()).resolve("audio.enc")
        val bytes=Files.readAllBytes(p);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(p,bytes)
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,key)}
    }
}
