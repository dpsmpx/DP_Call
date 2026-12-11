// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

data class ArchiveStorageUsage(val archiveBytes:Long,val freeBytes:Long)

/** Advisory thresholds, independent of hard journal reserve and size limits. */
data class ArchiveStorageThresholds(val archiveMiB:Int=1024,val freeMiB:Int=512){
    init {require(archiveMiB in ARCHIVE_CHOICES && freeMiB in FREE_CHOICES)}
    fun evaluate(usage:ArchiveStorageUsage)=ArchiveStorageWarning(
        archiveMiB>0 && usage.archiveBytes>=archiveMiB*MIB,
        freeMiB>0 && usage.freeBytes<=freeMiB*MIB)
    companion object{
        const val MIB=1024L*1024L
        val ARCHIVE_CHOICES=listOf(0,256,512,1024,2048,4096,8192)
        val FREE_CHOICES=listOf(0,128,256,512,1024,2048)
        fun fromStored(archive:Int,free:Int)=ArchiveStorageThresholds(
            archive.takeIf{it in ARCHIVE_CHOICES}?:1024,free.takeIf{it in FREE_CHOICES}?:512)
    }
}
data class ArchiveStorageWarning(val archiveHigh:Boolean,val freeLow:Boolean){
    val any:Boolean get()=archiveHigh||freeLow
}

/** Logical regular-file sizes inside the private archive tree, not device-wide
 * application usage. No symlink traversal, no metadata decryption, no mutation.
 * Fail explicitly rather than report an incomplete scan as a precise total.
 */
internal object ArchiveStorageScanner{
    fun scan(root:Path,guard:()->Unit,maxEntries:Int=250_000):ArchiveStorageUsage{
        require(maxEntries>0)
        guard()
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))throw IOException("Invalid archive root")
        var count=0
        var bytes=0L
        fun visit(){
            guard()
            if(++count>maxEntries)throw IOException("Archive storage scan limit")
        }
        Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                visit();return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                visit()
                if(attrs.isRegularFile)bytes=Math.addExact(bytes,attrs.size())
                return FileVisitResult.CONTINUE
            }
        })
        guard()
        return ArchiveStorageUsage(bytes,Files.getFileStore(root).usableSpace).also{guard()}
    }
}
