// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalLanguageModelsTest{
    @get:Rule val folder=TemporaryFolder()
    private val bytes=byteArrayOf(71,71,85,70,3,0,0,0,1,2,3)
    private val sample=AsrModel("fixture","1","test","test-only",
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)},bytes.size.toLong())
    @Test fun pinsMatchMeasuredArtifacts(){
        assertEquals(396705472L,LocalLanguageModel.Q4.bytes)
        assertEquals(639446688L,LocalLanguageModel.Q8.bytes)
        assertTrue(LocalLanguageModel.entries.all{it.sha256.matches(Regex("[0-9a-f]{64}"))&&it.license=="Apache-2.0"})
        assertEquals(2,LocalLanguageModel.entries.map{it.sha256}.distinct().size)
    }
    @Test fun headerPreservesExactBytes(){
        GgufHeader.checked(ByteArrayInputStream(bytes)).use{assertArrayEquals(bytes,it.readBytes())}
        val v2=bytes.copyOf().apply{this[4]=2}
        GgufHeader.checked(ByteArrayInputStream(v2)).use{assertArrayEquals(v2,it.readBytes())}
    }
    @Test fun badHeaderClosesInput(){
        var closed=false
        val input=object:ByteArrayInputStream(bytes.copyOf().apply{this[0]=0}){
            override fun close(){closed=true;super.close()}
        }
        assertThrows(IOException::class.java){GgufHeader.checked(input)}
        assertTrue(closed)
    }
    @Test fun unsupportedVersionAndTruncatedHeader(){
        assertThrows(IOException::class.java){GgufHeader.checked(ByteArrayInputStream(bytes.copyOf(7)))}
        assertThrows(IOException::class.java){GgufHeader.checked(ByteArrayInputStream(bytes.copyOf().apply{this[4]=4}))}
    }
    @Test fun cancellationBeforeRead(){
        val input=object:ByteArrayInputStream(bytes){
            override fun read(b:ByteArray,off:Int,len:Int):Int=error("must not read")
        }
        assertThrows(CancellationException::class.java){GgufHeader.checked(input){true}}
    }
    @Test fun metadataIsNotVerifiedAndCorruptionIsReported(){
        val root=folder.newFolder().toPath();val shelf=LocalModelShelf(root,0)
        assertEquals(ModelFileInfo(ModelFileState.MISSING,0),shelf.inspect(sample))
        val path=shelf.install(sample,{GgufHeader.checked(ByteArrayInputStream(bytes))})
        assertEquals(ModelFileState.PRESENT_UNVERIFIED,shelf.inspect(sample).state)
        assertEquals(ModelFileState.VERIFIED,shelf.inspect(sample,true).state)
        Files.write(path,bytes.copyOf().apply{this[8]=9})
        assertEquals(ModelFileState.PRESENT_UNVERIFIED,shelf.inspect(sample).state)
        assertEquals(ModelFileState.DAMAGED,shelf.inspect(sample,true).state)
        Files.write(path,byteArrayOf(1))
        assertEquals(ModelFileInfo(ModelFileState.DAMAGED,1),shelf.inspect(sample))
        assertTrue(shelf.remove(sample))
        assertEquals(ModelFileState.MISSING,shelf.inspect(sample).state)
    }
    @Test fun languageWeightNotConfusedWithAsr(){
        val root=folder.newFolder().toPath()
        val shelf=LocalModelShelf(root,0)
        val path=shelf.install(sample,{ByteArrayInputStream(bytes)})
        assertEquals(ModelFileState.MISSING,shelf.inspect(LocalLanguageModel.Q4).state)
        assertFalse(shelf.remove(LocalLanguageModel.Q8))
        assertTrue(Files.exists(path))
    }
    @Test fun knownLanguageWeightRejectsWrongSizeWithoutPublishing(){
        val root=folder.newFolder().toPath();val shelf=LocalModelShelf(root,0)
        assertThrows(IOException::class.java){shelf.install(LocalLanguageModel.Q4,{GgufHeader.checked(ByteArrayInputStream(bytes))})}
        assertEquals(ModelFileState.MISSING,shelf.inspect(LocalLanguageModel.Q4).state)
        Files.newDirectoryStream(root).use{assertFalse(it.iterator().hasNext())}
    }
    @Test fun interruptedInstallNeverAppearsAsPresent(){
        val root=folder.newFolder().toPath();val shelf=LocalModelShelf(root,0)
        Files.write(root.resolve(".model-interrupted.part"),bytes)
        assertEquals(ModelFileState.MISSING,shelf.inspect(LocalLanguageModel.Q4).state)
        shelf.discardInterruptedInstalls()
        Files.newDirectoryStream(root).use{assertFalse(it.iterator().hasNext())}
    }
    @Test fun cancellationCannotReportVerified(){
        val root=folder.newFolder().toPath();val shelf=LocalModelShelf(root,0)
        shelf.install(sample,{ByteArrayInputStream(bytes)})
        assertThrows(CancellationException::class.java){shelf.inspect(sample,true){true}}
    }
}
