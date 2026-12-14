// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.util.AtomicFile
import com.dpsmpx.dpcall.archive.ScreeningStorageCodec
import java.io.File
import java.io.FileNotFoundException

/** Callers serialize all reads and writes on their store-specific lock.
 * Never fall back to legacy preferences after a corrupt or interrupted file is observed. */
internal class AtomicScreeningFile(private val path:File,private val limit:Int){
    private val file=AtomicFile(path)
    fun read():ByteArray?{
        return try{
            file.openRead().use{ScreeningStorageCodec.boundedRead(it,limit)}
        }catch(e:FileNotFoundException){
            if(path.exists()||File(path.path+".bak").exists()||File(path.path+".new").exists())throw e
            null
        }
    }
    fun write(bytes:ByteArray){
        require(bytes.size in 1..limit)
        val stream=file.startWrite()
        try{
            stream.write(bytes)
            // Explicit fsync reports errors before the AtomicFile rename.
            stream.fd.sync()
            file.finishWrite(stream)
        }catch(e:Exception){
            file.failWrite(stream)
            throw e
        }
        // Android AtomicFile may only log certain rename failures. Never report success
        // unless the exact committed bytes can be read back.
        check(read()?.contentEquals(bytes)==true){"Screening snapshot commit not verified"}
    }
}
