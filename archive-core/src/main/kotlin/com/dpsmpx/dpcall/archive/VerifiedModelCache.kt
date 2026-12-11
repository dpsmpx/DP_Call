// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Process-local evidence for public extracted weights, never a substitute for verifying the ZIP.
 * Caller serializes native use and cache removal. No persistent trust-on-first-use metadata. */
class VerifiedModelCache(val root:Path){
    enum class Slot(val directory:String,val limit:Long){
        SPEECH("speech",512L*1024*1024),SPEAKER("speaker",64L*1024*1024)
    }
    private data class Entry(val directory:Boolean,val size:Long,val hash:String)
    private data class Evidence(val digest:String,val modelPath:Path,val entries:Map<String,Entry>)
    private val trusted=mutableMapOf<Slot,Evidence>()
    private fun check(cancelled:()->Boolean){
        if(cancelled())throw CancellationException("Model cache cancelled")
    }
    private fun directory(){
        Files.createDirectories(root)
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))throw IOException("Invalid cache root")
    }
    private fun snapshot(base:Path,slot:Slot,cancelled:()->Boolean):Map<String,Entry>{
        if(!Files.isDirectory(base,NOFOLLOW_LINKS))throw IOException("Missing model cache")
        val entries=linkedMapOf<String,Entry>()
        var bytes=0L
        val buffer=ByteArray(64*1024)
        fun add(path:Path,entry:Entry){
            check(cancelled)
            if(entries.size>=8192)throw IOException("Too many cache entries")
            entries[base.relativize(path).toString()]=entry
        }
        Files.walkFileTree(base,object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                add(dir,Entry(true,0,""));return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                check(cancelled)
                if(!attrs.isRegularFile||attrs.size()>slot.limit-bytes)throw IOException("Invalid cache entry")
                val md=MessageDigest.getInstance("SHA-256")
                var read=0L
                Files.newInputStream(file,NOFOLLOW_LINKS).use{input->
                    while(true){
                        check(cancelled)
                        val n=input.read(buffer)
                        if(n<0)break
                        if(n.toLong()>attrs.size()-read)throw IOException("Cache file changed")
                        md.update(buffer,0,n);read+=n
                    }
                }
                if(read!=attrs.size())throw IOException("Cache file changed")
                bytes+=read
                add(file,Entry(false,read,md.digest().joinToString(""){ "%02x".format(it.toInt() and 255) }))
                return FileVisitResult.CONTINUE
            }
        })
        return entries
    }
    fun prepare(slot:Slot,model:AsrModel,cancelled:()->Boolean={false},
                openVerified:()->InputStream,extract:(InputStream,Path)->Path):Path{
        check(cancelled)
        directory()
        val dest=root.resolve(slot.directory)
        // Verify authoritative source even on a warm cache hit.
        openVerified().use{input->
            check(cancelled)
            val previous=trusted[slot]
            if(previous?.digest==model.sha256){
                val valid=try{snapshot(dest,slot,cancelled)==previous.entries}catch(_:IOException){false}
                if(valid){check(cancelled);return previous.modelPath}
            }
            evict(slot)
            try{
                Files.createDirectory(dest)
                val path=extract(input,dest).toAbsolutePath().normalize()
                if(!path.startsWith(dest.toAbsolutePath().normalize())||!Files.isDirectory(path,NOFOLLOW_LINKS))
                    throw IOException("Invalid extracted model path")
                val entries=snapshot(dest,slot,cancelled)
                if(entries.values.none{!it.directory&&it.size>0})throw IOException("Empty model cache")
                check(cancelled)
                trusted[slot]=Evidence(model.sha256,path,entries)
                return path
            }catch(e:Exception){
                runCatching{evict(slot)}
                throw e
            }
        }
    }
    fun evict(slot:Slot){
        trusted.remove(slot)
        if(!Files.exists(root,NOFOLLOW_LINKS))return
        directory()
        val dest=root.resolve(slot.directory)
        if(!Files.exists(dest,NOFOLLOW_LINKS))return
        Files.walkFileTree(dest,object:SimpleFileVisitor<Path>(){
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                Files.delete(file);return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,exc:IOException?):FileVisitResult{
                if(exc!=null)throw exc
                Files.delete(dir);return FileVisitResult.CONTINUE
            }
        })
    }
    fun clear(){for(slot in Slot.entries)evict(slot)}
    /** Logical regular-file bytes, not filesystem allocation. Never follows symlinks. */
    fun bytes():Long{
        if(!Files.exists(root,NOFOLLOW_LINKS))return 0L
        directory()
        var bytes=0L
        for(slot in Slot.entries){
            val dest=root.resolve(slot.directory)
            if(!Files.exists(dest,NOFOLLOW_LINKS))continue
            Files.walkFileTree(dest,object:SimpleFileVisitor<Path>(){
                override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                    if(attrs.isRegularFile)bytes=Math.addExact(bytes,attrs.size())
                    return FileVisitResult.CONTINUE
                }
            })
        }
        return bytes
    }
}
