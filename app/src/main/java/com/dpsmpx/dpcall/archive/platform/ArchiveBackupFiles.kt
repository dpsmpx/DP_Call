// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import android.content.Context
import android.net.Uri
import com.dpsmpx.dpcall.archive.ArchiveBackup
import com.dpsmpx.dpcall.archive.ArchiveBackupReport
import com.dpsmpx.dpcall.archive.AuthorizedArchive
import com.dpsmpx.dpcall.archive.StagedArchiveBackup
import java.io.IOException
import java.util.concurrent.CancellationException

/** SAF stream adapter. No broad storage permission, persisted URI or plaintext staging. */
internal object ArchiveBackupFiles{
    private fun check(uri:Uri,cancelled:()->Boolean){
        require(uri.scheme=="content")
        if(cancelled())throw CancellationException("Backup cancelled")
    }
    fun export(context:Context,uri:Uri,archive:AuthorizedArchive,password:CharArray,
               cancelled:()->Boolean,progress:(Long)->Unit):ArchiveBackupReport{
        check(uri,cancelled)
        if(!archive.isAuthorized())throw SecurityException("Archive locked")
        return (context.contentResolver.openOutputStream(uri,"wt")?:throw IOException("Backup destination unavailable"))
            .buffered(64*1024).use{archive.exportBackup(it,password,cancelled,progress)}.also{check(uri,cancelled)}
    }
    fun stage(context:Context,uri:Uri,password:CharArray,parent:java.nio.file.Path,cancelled:()->Boolean,
              progress:(Long)->Unit):StagedArchiveBackup{
        check(uri,cancelled)
        return (context.contentResolver.openInputStream(uri)?:throw IOException("Backup source unavailable"))
            .buffered(64*1024).use{ArchiveBackup.stage(it,password,parent,cancelled,progress)}
    }
    fun verify(context:Context,uri:Uri,password:CharArray,cancelled:()->Boolean,progress:(Long)->Unit):ArchiveBackupReport{
        check(uri,cancelled)
        return (context.contentResolver.openInputStream(uri)?:throw IOException("Backup source unavailable"))
            .buffered(64*1024).use{ArchiveBackup.verify(it,password,cancelled,progress)}.also{check(uri,cancelled)}
    }
}
