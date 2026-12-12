// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

/** A generation is a pair of records + wrapped key. Only the small pointer is replaced.
 * All callers must serialize activation and archive writers. Never delete previous generations. */
class ArchiveGenerationLayout(private val base:Path){
    private val pointer get()=base.resolve("active-generation")
    fun activeDirectory():Path{
        if(Files.notExists(pointer,NOFOLLOW_LINKS))return base
        if(!Files.isRegularFile(pointer,NOFOLLOW_LINKS)||Files.size(pointer)!=36L)throw IOException("Invalid archive generation")
        val id=String(Files.readAllBytes(pointer),Charsets.US_ASCII)
        if(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false).not())throw IOException("Invalid generation id")
        val dir=base.resolve("generation-$id")
        if(!Files.isDirectory(dir,NOFOLLOW_LINKS)||!Files.isDirectory(dir.resolve("records"),NOFOLLOW_LINKS)||
            !Files.isRegularFile(dir.resolve("key-envelope"),NOFOLLOW_LINKS))throw IOException("Incomplete archive generation")
        return dir
    }
    fun activate(stage:Path,expected:Path,wrapped:ByteArray,guard:()->Unit={}):Path=synchronized(LOCK){
        guard()
        check(activeDirectory()==expected){"Archive generation changed"}
        require(isStage(base,stage)&&Files.isDirectory(stage,NOFOLLOW_LINKS))
        require(wrapped.size==61&&wrapped[0]==1.toByte()||
            wrapped.size==1+PasswordKeyEnvelope.ENVELOPE_SIZE&&wrapped[0]==2.toByte())
        val id=UUID.randomUUID().toString()
        val dir=Files.createDirectory(base.resolve("generation-$id"))
        FileOutputStream(dir.resolve("key-envelope").toFile()).use{it.write(wrapped);it.fd.sync()}
        guard()
        Files.move(stage,dir.resolve("records"),StandardCopyOption.ATOMIC_MOVE)
        val pending=Files.createTempFile(base,".active-",".part")
        try{
            FileOutputStream(pending.toFile()).use{it.write(id.toByteArray(Charsets.US_ASCII));it.fd.sync()}
            guard()
            check(activeDirectory()==expected)
            Files.move(pending,pointer,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            dir
        }finally{Files.deleteIfExists(pending)}
    }
    companion object{
        private val LOCK=Any()
        private fun isStage(base:Path,stage:Path)=stage.parent==base&&stage.fileName.toString().startsWith(".backup-restore-")
        fun discardStaging(base:Path,stage:Path){
            require(isStage(base,stage))
            if(Files.notExists(stage,NOFOLLOW_LINKS))return
            require(Files.isDirectory(stage,NOFOLLOW_LINKS))
            Files.walkFileTree(stage,object:SimpleFileVisitor<Path>(){
                override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                    Files.delete(file);return FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(dir:Path,exc:IOException?):FileVisitResult{
                    if(exc!=null)throw exc
                    Files.delete(dir);return FileVisitResult.CONTINUE
                }
            })
        }
    }
}
