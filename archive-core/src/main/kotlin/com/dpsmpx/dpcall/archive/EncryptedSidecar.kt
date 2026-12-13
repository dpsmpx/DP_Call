// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.crypto.SecretKey

/** Internal bounded sidecar I/O. Caller owns the existing archive store monitor
 * and authorizes the operation. File format, AAD and filenames remain unchanged.
 * The decoder runs only after authenticated decryption completes. */
internal class EncryptedSidecar(private val key:SecretKey){
    fun <T> read(file:Path,context:ByteArray,limit:Int,guard:()->Unit,
                 decode:(InputStream)->T):T{
        val clear=BoundedBytes(limit)
        try{
            Files.newInputStream(file).use{
                AuthenticatedChunks.decrypt(it,clear,key,context,limit.toLong())
            }
            guard()
            return clear.withInput(decode)
        }finally{clear.wipe()}
    }

    /** Encrypt only into a private temporary file, fsync, then atomic replacement.
     * No plaintext file, no non-atomic fallback, no extra full-size buffer copy.
     * Encode callbacks preserve each caller's existing authorization checkpoints. */
    fun write(file:Path,prefix:String,context:ByteArray,limit:Int,guard:()->Unit,
              encode:(OutputStream)->Unit){
        val clear=BoundedBytes(limit)
        var pending:Path?=null
        try{
            encode(clear)
            val temp=Files.createTempFile(file.parent,prefix,".part")
            pending=temp
            FileOutputStream(temp.toFile()).use{out->
                clear.withInput{input->AuthenticatedChunks.encrypt(input,out,key,context)}
                out.fd.sync()
            }
            guard()
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }finally{clear.wipe();pending?.let{Files.deleteIfExists(it)}}
    }
}
