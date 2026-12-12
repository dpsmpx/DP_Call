// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

data class ArchiveGeneration(val id:String,val active:Boolean,val passwordProtected:Boolean)
data class ArchiveGenerationInventory(val generations:List<ArchiveGeneration>,val incomplete:Int)
class ArchiveRecoveryInventory internal constructor(val inventory:ArchiveGenerationInventory,
    val pointerInvalid:Boolean,internal val pointerBytes:ByteArray?)

/** A generation is a pair of records + wrapped key. Only the small pointer is replaced.
 * All callers must serialize activation and archive writers. Never delete previous generations. */
class ArchiveGenerationLayout(private val base:Path){
    private val pointer get()=base.resolve("active-generation")
    fun activeDirectory():Path{
        if(Files.notExists(pointer,NOFOLLOW_LINKS))return base
        if(!Files.isRegularFile(pointer,NOFOLLOW_LINKS)||Files.size(pointer)!=36L)throw IOException("Invalid archive generation")
        val id=String(Files.readAllBytes(pointer),Charsets.US_ASCII)
        if(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false).not())throw IOException("Invalid generation id")
        val dir=directory(id)
        if(!Files.isDirectory(dir,NOFOLLOW_LINKS)||!Files.isDirectory(dir.resolve("records"),NOFOLLOW_LINKS)||
            !Files.isRegularFile(dir.resolve("key-envelope"),NOFOLLOW_LINKS))throw IOException("Incomplete archive generation")
        return dir
    }
    private fun directory(id:String):Path{
        require(UUID.fromString(id).toString()==id)
        return if(id==LEGACY)base else base.resolve("generation-$id")
    }
    private fun envelopeMode(dir:Path):Boolean{
        val file=dir.resolve("key-envelope")
        if(!Files.isDirectory(dir,NOFOLLOW_LINKS)||!Files.isDirectory(dir.resolve("records"),NOFOLLOW_LINKS)||
            !Files.isRegularFile(file,NOFOLLOW_LINKS))throw IOException("Incomplete archive generation")
        val size=Files.size(file)
        val mode=Files.newInputStream(file,NOFOLLOW_LINKS).use{it.read()}
        if(mode==1&&size==61L)return false
        if(mode==2&&size==1L+PasswordKeyEnvelope.ENVELOPE_SIZE)return true
        throw IOException("Invalid key envelope")
    }
    fun inventory(guard:()->Unit={}):ArchiveGenerationInventory=synchronized(LOCK){
        guard()
        inventoryFor(activeDirectory(),guard)
    }
    private fun pointerSnapshot():ByteArray?{
        if(Files.notExists(pointer,NOFOLLOW_LINKS))return null
        if(!Files.isRegularFile(pointer,NOFOLLOW_LINKS)||Files.size(pointer)>4096L)
            throw IOException("Unsupported damaged generation pointer")
        return Files.readAllBytes(pointer).also{if(it.size>4096)throw IOException("Pointer too large")}
    }
    private fun requireSnapshot(expected:ByteArray?){
        val actual=pointerSnapshot()
        check(if(expected==null)actual==null else actual!=null&&expected.contentEquals(actual)){"Archive pointer changed"}
    }
    fun recoveryInventory(guard:()->Unit={}):ArchiveRecoveryInventory=synchronized(LOCK){
        guard()
        val snapshot=pointerSnapshot()
        val active=try{activeDirectory()}catch(_:IOException){null}
        val result=inventoryFor(active,guard)
        requireSnapshot(snapshot)
        ArchiveRecoveryInventory(result,active==null,snapshot)
    }
    private fun inventoryFor(active:Path?,guard:()->Unit):ArchiveGenerationInventory{
        val rows=ArrayList<ArchiveGeneration>()
        var incomplete=0
        fun add(id:String,dir:Path){
            guard()
            val mode=try{envelopeMode(dir)}catch(_:IOException){incomplete++;return}
            rows.add(ArchiveGeneration(id,dir==active,mode))
        }
        if(Files.exists(base.resolve("records"),NOFOLLOW_LINKS)||Files.exists(base.resolve("key-envelope"),NOFOLLOW_LINKS))
            add(LEGACY,base)
        if(Files.isDirectory(base,NOFOLLOW_LINKS))Files.newDirectoryStream(base,"generation-*").use{dirs->
            for(dir in dirs){
                guard()
                if(rows.size+incomplete>=4096)throw IOException("Generation inventory limit")
                val id=dir.fileName.toString().removePrefix("generation-")
                if(id==LEGACY||!runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false)){incomplete++;continue}
                add(id,dir)
            }
        }
        guard()
        return ArchiveGenerationInventory(rows.sortedWith(compareByDescending<ArchiveGeneration>{it.active}.thenBy{it.id}),incomplete)
    }
    /** Target is selected by canonical identifier only; no external paths or writes. */
    fun target(id:String):Path=directory(id).also{envelopeMode(it)}
    fun switchTo(id:String,expected:Path,guard:()->Unit={},validate:(Path)->Unit):Path=synchronized(LOCK){
        guard()
        check(activeDirectory()==expected){"Archive generation changed"}
        val target=target(id)
        require(target!=expected)
        validate(target)
        guard()
        check(activeDirectory()==expected)
        publish(id,expected,guard)
        target
    }
    /** Explicit recovery; caller authenticates and validates target before publication. */
    fun recoverTo(id:String,plan:ArchiveRecoveryInventory,guard:()->Unit={},validate:(Path)->Unit):Path=synchronized(LOCK){
        guard()
        requireSnapshot(plan.pointerBytes)
        check(plan.inventory.generations.any{it.id==id&&!it.active}){"Target not in recovery inventory"}
        val target=target(id)
        validate(target)
        guard()
        requireSnapshot(plan.pointerBytes)
        plan.pointerBytes?.let{bytes->
            val evidence=Files.createTempFile(base,"active-pointer-recovery-",".bak")
            FileOutputStream(evidence.toFile()).use{it.write(bytes);it.fd.sync()}
        }
        publishChecked(id,guard){requireSnapshot(plan.pointerBytes)}
        target
    }
    fun totalStorage(guard:()->Unit={}):ArchiveStorageUsage=synchronized(LOCK){
        ArchiveStorageScanner.scan(base,guard,maxEntries=1_000_000)
    }
    private fun publish(id:String,expected:Path,guard:()->Unit)=
        publishChecked(id,guard){check(activeDirectory()==expected){"Archive generation changed"}}
    private fun publishChecked(id:String,guard:()->Unit,checkExpected:()->Unit){
        val pending=Files.createTempFile(base,".active-",".part")
        try{
            FileOutputStream(pending.toFile()).use{it.write(id.toByteArray(Charsets.US_ASCII));it.fd.sync()}
            guard()
            checkExpected()
            Files.move(pending,pointer,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }finally{Files.deleteIfExists(pending)}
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
        publish(id,expected,guard)
        dir
    }
    companion object{
        const val LEGACY="00000000-0000-0000-0000-000000000000"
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
