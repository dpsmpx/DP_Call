// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Exact byte readback in addition to container authentication. No extra disk copy. */
object ArchiveBackupTransfer{
    fun writeAndVerify(openOutput:()->OutputStream,openInput:()->InputStream,
                       write:(OutputStream)->ArchiveBackupReport,verify:(InputStream)->ArchiveBackupReport,
                       guard:()->Unit={},onVerifying:()->Unit={}):ArchiveBackupReport{
        guard()
        val writtenHash=MessageDigest.getInstance("SHA-256")
        val written=DigestOutputStream(openOutput().buffered(64*1024),writtenHash).use{write(it)}
        guard()
        val expected=writtenHash.digest()
        onVerifying()
        guard()
        val readHash=MessageDigest.getInstance("SHA-256")
        val verified=DigestInputStream(openInput().buffered(64*1024),readHash).use{verify(it)}
        guard()
        if(written!=verified||!MessageDigest.isEqual(expected,readHash.digest()))
            throw IOException("Backup exact readback mismatch")
        return verified
    }

    /** Source close can fail after stage has succeeded. Retain ownership until
     * close and final cancellation check have both succeeded. */
    fun stageFrom(openInput:()->InputStream,password:CharArray,parent:Path,
                  cancelled:()->Boolean={false},progress:(Long)->Unit={}):StagedArchiveBackup{
        if(cancelled())throw CancellationException("Backup cancelled")
        var staged:StagedArchiveBackup?=null
        try{
            openInput().buffered(64*1024).use{
                staged=ArchiveBackup.stage(it,password,parent,cancelled,progress)
            }
            if(cancelled())throw CancellationException("Backup cancelled")
            return requireNotNull(staged)
        }catch(e:Throwable){
            staged?.let{
                try{ArchiveGenerationLayout.discardStaging(parent,it.directory)}
                catch(cleanup:Exception){e.addSuppressed(cleanup)}
            }
            throw e
        }
    }
}
