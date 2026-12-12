// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

// Serialize final publication with explicit recovery within this process.
private val pendingPublicationLock=Any()

data class PendingStorage(val completedBytes:Long,val interruptedBytes:Long,val freeBytes:Long)
data class PendingRecovery(val recovered:Int,val retained:Int)

/**
 * Restricted worker capability for ONE explicitly authorized recording.
 * No archive key, catalog, decryption or generic filesystem API is exposed.
 * Use append/drain/finish/close on a single IO worker. stopAccepting is safe
 * from the control thread and must precede detaching the native callbacks.
 * The caller must enforce live remote consent and actual capture indication.
 */
class RecordingWriteSession internal constructor(
    val id:UUID,
    private val stage:Path,
    private val target:Path,
    private val journal:EncryptedPcmJournal,
    private val accepting:AtomicBoolean,
    private val withinWindow:()->Boolean,
    private val captureAllowed:()->Boolean
):AutoCloseable {
    private var finished=false
    private var closed=false
    fun stopAccepting(){accepting.set(false)}
    /** Thread-safe gate; same absolute monotonic window as the journal. */
    fun canAccept():Boolean=captureAllowed()
    fun append(frame:PcmFrame,bytes:ByteArray){
        check(!closed)
        journal.append(frame,bytes)
    }
    fun drain(buffer:PcmCaptureBuffer,session:PcmCaptureBuffer.Session,
              direction:PcmDirection,scratch:ByteArray,limit:Int=32):Int {
        check(!closed)
        return journal.drain(buffer,session,direction,scratch,limit)
    }
    /** Explicit normal stop. Does not extend the capture window or unlock the archive. */
    fun finish(droppedFrames:Long):UUID {
        check(!closed)
        stopAccepting()
        try{
            synchronized(pendingPublicationLock){
                journal.finish(droppedFrames,withinWindow)
                if(!withinWindow())throw SecurityException("Recording authorization expired")
                if(Files.exists(target,NOFOLLOW_LINKS))throw IOException("Recording already exists")
                Files.move(stage,target,StandardCopyOption.ATOMIC_MOVE)
                finished=true;closed=true
            }
            return id
        }catch(e:Exception){close();throw e}
    }
    override fun close(){
        if(closed)return
        closed=true;stopAccepting()
        try{journal.close()}finally{
            // Never recurse or delete unexpected files. Preserve interrupted data
            // if a journal has already been finalized but directory publication failed.
            if(!finished && !Files.exists(stage.resolve("$id.pcm.enc"),NOFOLLOW_LINKS)){
                Files.deleteIfExists(stage.resolve("key.enc"))
                Files.deleteIfExists(stage)
            }
        }
    }
}

/** Internal private pending directory. Existing archive authorization is required
 * to mint or read a recording capability. Only the ephemeral per-recording AES
 * key reaches the recorder. Master key remains in the authorized store. */
internal class PendingRecordings(private val root:Path,private val archiveKey:SecretKey) {
    private fun context(id:UUID)="dp-call-pending-recording-key-v1:$id".toByteArray(Charsets.UTF_8)
    private fun target(id:UUID)=root.resolve(id.toString())
    fun prepare(guard:()->Unit,consent:()->Boolean,elapsedMs:()->Long,
                durationMs:Long=15*60*1000L):RecordingWriteSession {
        require(durationMs in 1..4*60*60*1000L)
        guard()
        if(!consent())throw SecurityException("Recording consent required")
        val issued=elapsedMs()
        val captureWindow={val now=elapsedMs();now>=issued && now-issued<durationMs}
        // Separate short finalization window permits a normal stop at the time limit.
        val commitWindow={val now=elapsedMs();now>=issued && now-issued<durationMs+30_000L}
        val accepting=AtomicBoolean(true)
        val captureAllowed={accepting.get() && captureWindow() && consent()}
        Files.createDirectories(root)
        val id=UUID.randomUUID()
        val stage=Files.createDirectory(root.resolve(".recording-$id"))
        val raw=ByteArray(32).also(SecureRandom()::nextBytes)
        var journal:EncryptedPcmJournal?=null
        try{
            val dataKey=SecretKeySpec(raw,"AES")
            FileOutputStream(stage.resolve("key.enc").toFile()).use{out->
                AuthenticatedChunks.encrypt(ByteArrayInputStream(raw),out,archiveKey,context(id))
                out.fd.sync()
            }
            guard()
            journal=EncryptedPcmJournal.open(stage,dataKey,captureAllowed,id=id)
            guard()
            return RecordingWriteSession(id,stage,target(id),journal,accepting,commitWindow,captureAllowed)
        }catch(e:Exception){
            try{journal?.close()}finally{
                Files.deleteIfExists(stage.resolve("key.enc"));Files.deleteIfExists(stage)
            }
            throw e
        }finally{raw.fill(0)}
    }
    fun ids(guard:()->Unit):List<UUID>{
        guard()
        if(Files.notExists(root))return emptyList()
        return Files.newDirectoryStream(root).use{dirs->
            dirs.mapNotNull{dir->
                guard()
                val name=dir.fileName.toString()
                val id=runCatching{UUID.fromString(name)}.getOrNull()?:return@mapNotNull null
                if(id.toString()!=name || !Files.isDirectory(dir,NOFOLLOW_LINKS) ||
                    !Files.isRegularFile(dir.resolve("key.enc"),NOFOLLOW_LINKS) ||
                    !Files.isRegularFile(dir.resolve("$id.pcm.enc"),NOFOLLOW_LINKS))null else id
            }.sorted()
        }.also{guard()}
    }
    /** Unlike the normal listing, malformed finalized entries must fail validation.
     * Interrupted stages are retained but are not part of the finalized journal set. */
    fun validateCompleted(guard:()->Unit):Int=synchronized(pendingPublicationLock){
        guard()
        if(Files.notExists(root,NOFOLLOW_LINKS))return@synchronized 0
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))throw IOException("Invalid pending root")
        var count=0
        Files.newDirectoryStream(root).use{dirs->
            for(dir in dirs){
                guard()
                val name=dir.fileName.toString()
                if(name.startsWith(".recording-"))continue
                val id=runCatching{UUID.fromString(name)}.getOrNull()
                    ?:throw IOException("Invalid pending entry")
                if(id.toString()!=name||!Files.isDirectory(dir,NOFOLLOW_LINKS))throw IOException("Invalid pending directory")
                val expected=setOf("key.enc","$id.pcm.enc")
                if(Files.newDirectoryStream(dir).use{it.map{p->p.fileName.toString()}.toSet()}!=expected)
                    throw IOException("Incomplete pending journal")
                withKey(dir,id,guard){key->PcmJournalWav.inspect(dir,id,key,guard)}
                count++
            }
        }
        guard()
        count
    }
    fun interruptedCount(guard:()->Unit):Int{
        guard()
        if(Files.notExists(root))return 0
        return Files.newDirectoryStream(root,".recording-*").use{dirs->
            dirs.count{guard();Files.isDirectory(it,NOFOLLOW_LINKS)}
        }.also{guard()}
    }
    /** Explicit foreground recovery only. Never repair a truncated journal or
     * regenerate its authenticated footer. An already completed stage is checked
     * in full, then published without overwriting any destination.
     */
    fun recover(guard:()->Unit):PendingRecovery = synchronized(pendingPublicationLock){
        guard()
        if(Files.notExists(root))return@synchronized PendingRecovery(0,0)
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))throw IOException("Invalid pending root")
        var recovered=0
        var retained=0
        Files.newDirectoryStream(root,".recording-*").use{dirs->
            for(dir in dirs){
                guard()
                if(!Files.isDirectory(dir,NOFOLLOW_LINKS))continue
                val name=dir.fileName.toString().removePrefix(".recording-")
                val id=runCatching{UUID.fromString(name)}.getOrNull()
                if(id==null || id.toString()!=name || Files.exists(target(id),NOFOLLOW_LINKS) ||
                    !Files.isRegularFile(dir.resolve("$id.pcm.enc"),NOFOLLOW_LINKS)){
                    retained++;continue
                }
                val valid=try{
                    // Unknown files or partial siblings are not silently moved.
                    val expected=setOf("key.enc","$id.pcm.enc")
                    if(Files.newDirectoryStream(dir).use{it.map{p->p.fileName.toString()}.toSet()}!=expected)
                        false
                    else withKey(dir,id,guard){key->PcmJournalWav.inspect(dir,id,key,guard);true}
                }catch(e:java.util.concurrent.CancellationException){throw e}
                catch(e:SecurityException){throw e}
                catch(_:IOException){false}
                catch(_:java.security.GeneralSecurityException){false}
                guard()
                if(!valid){retained++;continue}
                if(Files.exists(target(id),NOFOLLOW_LINKS)){retained++;continue}
                try{Files.move(dir,target(id),StandardCopyOption.ATOMIC_MOVE);recovered++}
                catch(_:IOException){retained++}
            }
        }
        guard()
        PendingRecovery(recovered,retained)
    }

    /** Logical sizes of regular files directly inside known pending directories.
     * No symlink traversal, unknown directories or recursive deletion.
     */
    fun storage(guard:()->Unit):PendingStorage {
        guard()
        if(Files.notExists(root)){
            val parent=root.parent
            val free=if(parent!=null && Files.exists(parent))Files.getFileStore(parent).usableSpace else 0L
            return PendingStorage(0,0,free)
        }
        if(!Files.isDirectory(root,NOFOLLOW_LINKS))throw IOException("Invalid pending root")
        var completed=0L
        var interrupted=0L
        Files.newDirectoryStream(root).use{dirs->
            for(dir in dirs){
                guard()
                if(!Files.isDirectory(dir,NOFOLLOW_LINKS))continue
                val name=dir.fileName.toString()
                val staged=name.startsWith(".recording-")
                val id=name.removePrefix(".recording-")
                if(!staged && runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false).not())continue
                Files.newDirectoryStream(dir).use{files->
                    for(file in files){
                        guard()
                        if(!Files.isRegularFile(file,NOFOLLOW_LINKS))continue
                        val size=Files.size(file)
                        if(staged)interrupted=Math.addExact(interrupted,size)
                        else completed=Math.addExact(completed,size)
                    }
                }
            }
        }
        guard()
        return PendingStorage(completed,interrupted,Files.getFileStore(root).usableSpace)
    }

    fun source(id:UUID,direction:PcmDirection,guard:()->Unit):Pair<PcmJournalInfo,AudioSource> =
        withKey(target(id),id,guard){key->PcmJournalWav.source(target(id),id,key,direction,guard)}

    private fun <T> withKey(dir:Path,id:UUID,guard:()->Unit,action:(SecretKey)->T):T {
        guard()
        val envelope=dir.resolve("key.enc")
        if(!Files.isDirectory(dir,NOFOLLOW_LINKS)||!Files.isRegularFile(envelope,NOFOLLOW_LINKS))
            throw IOException("Pending recording missing")
        val raw=ByteArray(32)
        var used=0
        val sink=object:java.io.OutputStream(){
            override fun write(b:Int){
                if(used>=raw.size)throw IOException("Invalid recording key")
                raw[used++]=b.toByte()
            }
            override fun write(b:ByteArray,off:Int,len:Int){
                if(len>raw.size-used)throw IOException("Invalid recording key")
                b.copyInto(raw,used,off,off+len);used+=len
            }
        }
        try{
            Files.newInputStream(envelope).use{
                AuthenticatedChunks.decrypt(it,sink,archiveKey,context(id),32)
            }
            if(used!=32)throw IOException("Invalid recording key")
            guard()
            return action(SecretKeySpec(raw,"AES"))
        }finally{raw.fill(0)}
    }
}
