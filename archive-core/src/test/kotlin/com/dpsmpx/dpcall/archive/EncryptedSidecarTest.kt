// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CancellationException
import javax.crypto.spec.SecretKeySpec

class EncryptedSidecarTest{
    @get:Rule val folder=TemporaryFolder()
    private val key=SecretKeySpec(ByteArray(32){7},"AES")
    private val context="test-sidecar".toByteArray()
    private val io=EncryptedSidecar(key)

    @Test fun roundTripAndOldCodecCompatibility(){
        val file=folder.root.toPath().resolve("data.enc")
        val data=ByteArray(8193){(it%251).toByte()}
        io.write(file,".test-",context,data.size,{}){it.write(data)}
        val clear=java.io.ByteArrayOutputStream()
        Files.newInputStream(file).use{AuthenticatedChunks.decrypt(it,clear,key,context,data.size.toLong())}
        assertArrayEquals(data,clear.toByteArray())
        assertArrayEquals(data,io.read(file,context,data.size,{}){it.readBytes()})
    }
    @Test fun oldWriterCanBeRead(){
        val file=folder.root.toPath().resolve("data.enc")
        val data=byteArrayOf(1,2,3)
        Files.newOutputStream(file).use{AuthenticatedChunks.encrypt(data.inputStream(),it,key,context)}
        assertArrayEquals(data,io.read(file,context,3,{}){it.readBytes()})
    }
    @Test fun cancellationBeforeAtomicReplacementPreservesOld(){
        val root=folder.root.toPath()
        val file=root.resolve("data.enc")
        io.write(file,".test-",context,10,{}){it.write(1)}
        assertThrows(CancellationException::class.java){
            io.write(file,".test-",context,10,{throw CancellationException()}){it.write(2)}
        }
        assertArrayEquals(byteArrayOf(1),io.read(file,context,10,{}){it.readBytes()})
        Files.newDirectoryStream(root,".test-*.part").use{assertFalse(it.iterator().hasNext())}
    }
    @Test fun encodeFailureLeavesNoFile(){
        val file=folder.root.toPath().resolve("data.enc")
        assertThrows(IOException::class.java){io.write(file,".test-",context,2,{}){it.write(byteArrayOf(1,2,3))}}
        assertFalse(Files.exists(file))
    }
    @Test fun wrongContextNeverCallsDecoder(){
        val file=folder.root.toPath().resolve("data.enc")
        io.write(file,".test-",context,10,{}){it.write(1)}
        var called=false
        try{
            io.read(file,"wrong".toByteArray(),10,{}){called=true}
            fail("wrong context accepted")
        }catch(_:Exception){}
        assertFalse(called)
    }
    @Test fun revokedReadNeverCallsDecoder(){
        val file=folder.root.toPath().resolve("data.enc")
        io.write(file,".test-",context,10,{}){it.write(1)}
        var called=false
        assertThrows(SecurityException::class.java){
            io.read(file,context,10,{throw SecurityException()}){called=true}
        }
        assertFalse(called)
    }
    @Test fun readBoundCannotBeBypassed(){
        val file=folder.root.toPath().resolve("data.enc")
        io.write(file,".test-",context,10,{}){it.write(byteArrayOf(1,2,3))}
        assertThrows(IOException::class.java){io.read(file,context,2,{}){it.readBytes()}}
    }
    @Test fun borrowedInputOnlyExposesInitializedBytes(){
        val bytes=BoundedBytes(100)
        try{
            bytes.write(byteArrayOf(3,4,5))
            assertArrayEquals(byteArrayOf(3,4,5),bytes.withInput{it.readBytes()})
            bytes.wipe()
            assertEquals(-1,bytes.withInput{it.read()})
        }finally{bytes.wipe()}
    }
}
