// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

data class ArchiveBackupReport(val files:Int,val ciphertextBytes:Long)
data class StagedArchiveBackup(val directory:Path,val passwordEnvelope:ByteArray,val report:ArchiveBackupReport)

/** Portable ciphertext snapshot. Never writes to a live archive. Paths and file sizes
 * are not confidential; all archive payloads are already encrypted. */
object ArchiveBackup{
    private const val MAGIC=0x44504231 // DPB1
    private const val MAX_FILES=250_000
    private const val MAX_FILE=64L*1024*1024*1024
    private const val MAX_TOTAL=1024L*1024*1024*1024
    private const val BUFFER=64*1024
    private val roots=setOf("asr-queue.enc","tasks.enc","system-call-history.enc","system-call-links.enc","peer-history.enc","contact-notes.enc","analysis-templates.enc","audio-bookmarks.enc","recording-labels.enc","saved-searches.enc")
    private val recordFiles=setOf("audio.enc","meta.enc","transcript.enc","asr-intent.enc")
    private fun uuid(s:String)=runCatching{UUID.fromString(s).toString()==s}.getOrDefault(false)
    internal fun allowed(name:String):Boolean{
        val p=name.split('/')
        return when(p.size){
            1->p[0] in roots || (p[0].startsWith("asr-queue-quarantine-")&&p[0].endsWith(".enc")&&
                uuid(p[0].removePrefix("asr-queue-quarantine-").removeSuffix(".enc")))
            2->uuid(p[0])&&p[1] in recordFiles
            3->p[0]==".p2p-recordings"&&uuid(p[1])&&(p[2]=="key.enc"||p[2]=="${p[1]}.pcm.enc")
            else->false
        }
    }
    private fun mac(raw:ByteArray):Mac{
        val derivation=Mac.getInstance("HmacSHA256")
        derivation.init(SecretKeySpec(raw,"HmacSHA256"))
        val derived=derivation.doFinal("DPCall:archive-backup-auth:v1".toByteArray(Charsets.UTF_8))
        try{return Mac.getInstance("HmacSHA256").apply{init(SecretKeySpec(derived,"HmacSHA256"))}}
        finally{derived.fill(0)}
    }
    private fun header(envelope:ByteArray):ByteArray=
        ByteArrayOutputStream().also{b->DataOutputStream(b).use{it.writeInt(MAGIC);it.write(envelope)}}.toByteArray()
    private fun authenticatedOut(output:OutputStream,mac:Mac)=object:OutputStream(){
        override fun write(b:Int){output.write(b);mac.update(b.toByte())}
        override fun write(b:ByteArray,off:Int,len:Int){output.write(b,off,len);mac.update(b,off,len)}
        override fun flush(){output.flush()}
    }
    private fun authenticatedIn(input:InputStream,mac:Mac)=object:InputStream(){
        override fun read():Int=input.read().also{if(it>=0)mac.update(it.toByte())}
        override fun read(b:ByteArray,off:Int,len:Int):Int=input.read(b,off,len).also{if(it>0)mac.update(b,off,it)}
    }
    private class Limits{
        var files=0;var bytes=0L
        fun add(size:Long){
            if(size !in 1..MAX_FILE||files>=MAX_FILES||size>MAX_TOTAL-bytes)throw IOException("Backup limit exceeded")
            files++;bytes+=size
        }
        fun report()=ArchiveBackupReport(files,bytes)
    }
    private fun transfer(input:InputStream,output:OutputStream?,size:Long,guard:()->Unit,buffer:ByteArray,progress:(Long)->Unit={}){
        var left=size
        while(left>0){
            guard()
            val n=input.read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
            if(n<=0)throw EOFException("Incomplete backup entry")
            output?.write(buffer,0,n)
            left-=n
            progress(size-left)
        }
        guard()
    }

    internal fun write(root:Path,key:SecretKey,output:OutputStream,password:CharArray,guard:()->Unit,
                       progress:(Long)->Unit={}):ArchiveBackupReport{
        guard()
        require(Files.isDirectory(root,NOFOLLOW_LINKS))
        val raw=requireNotNull(key.encoded)
        val envelope:ByteArray
        val auth:Mac
        try{
            require(raw.size==32)
            envelope=PasswordKeyEnvelope.wrap(password,raw)
            auth=mac(raw)
        }finally{raw.fill(0)}
        guard()
        val h=header(envelope)
        output.write(h);auth.update(h)
        val out=DataOutputStream(authenticatedOut(output,auth))
        val limits=Limits()
        val buffer=ByteArray(BUFFER)
        fun entry(file:Path,name:String){
            guard()
            require(allowed(name))
            if(!Files.isRegularFile(file,NOFOLLOW_LINKS))throw IOException("Invalid backup file")
            val size=Files.size(file)
            limits.add(size)
            out.writeBoolean(true);out.writeUTF(name);out.writeLong(size)
            Files.newInputStream(file,NOFOLLOW_LINKS).use{input->
                transfer(input,out,size,guard,buffer){done->progress(limits.bytes-size+done)}
                if(input.read()!=-1)throw IOException("Backup source changed")
            }
        }
        fun record(dir:Path,id:String){
            if(!Files.isDirectory(dir,NOFOLLOW_LINKS))throw IOException("Invalid record directory")
            for(name in recordFiles.sorted()){
                val file=dir.resolve(name)
                if(name=="audio.enc"||name=="meta.enc"||!Files.notExists(file,NOFOLLOW_LINKS))entry(file,"$id/$name")
            }
        }
        try{
            Files.newDirectoryStream(root).use{children->
                for(child in children){
                    guard()
                    val name=child.fileName.toString()
                    when{
                        uuid(name)->record(child,name)
                        allowed(name)->entry(child,name)
                        name==".p2p-recordings"->{
                            if(!Files.isDirectory(child,NOFOLLOW_LINKS))throw IOException("Invalid pending root")
                            Files.newDirectoryStream(child).use{pending->
                                for(dir in pending){
                                    guard()
                                    val id=dir.fileName.toString()
                                    if(!uuid(id))continue
                                    if(!Files.isDirectory(dir,NOFOLLOW_LINKS))throw IOException("Invalid pending directory")
                                    entry(dir.resolve("key.enc"),"$name/$id/key.enc")
                                    entry(dir.resolve("$id.pcm.enc"),"$name/$id/$id.pcm.enc")
                                }
                            }
                        }
                    }
                }
            }
            guard()
            out.writeBoolean(false);out.flush()
            output.write(auth.doFinal());output.flush()
            guard()
            return limits.report()
        }finally{buffer.fill(0)}
    }
    fun verify(input:InputStream,password:CharArray,cancelled:()->Boolean={false},progress:(Long)->Unit={}):ArchiveBackupReport=
        read(input,password,null,{if(cancelled())throw java.util.concurrent.CancellationException("Backup cancelled")},progress).second
    /** Create only a fresh private staging directory beneath caller's trusted parent.
     * Caller must never point parent at the live archive. No installation/merge here. */
    fun stage(input:InputStream,password:CharArray,privateParent:Path,cancelled:()->Boolean={false},progress:(Long)->Unit={}):StagedArchiveBackup{
        require(Files.isDirectory(privateParent,NOFOLLOW_LINKS))
        val guard={if(cancelled())throw java.util.concurrent.CancellationException("Backup cancelled")}
        guard()
        val directory=Files.createTempDirectory(privateParent,".backup-restore-")
        var success=false
        try{
            val (envelope,report)=read(input,password,directory,guard,progress)
            guard()
            success=true
            return StagedArchiveBackup(directory,envelope,report)
        }finally{
            if(!success){
                // Only this newly created staging tree, never live files; do not follow links.
                Files.walkFileTree(directory,object:java.nio.file.SimpleFileVisitor<Path>(){
                    override fun visitFile(file:Path,attrs:java.nio.file.attribute.BasicFileAttributes):java.nio.file.FileVisitResult{
                        Files.deleteIfExists(file);return java.nio.file.FileVisitResult.CONTINUE
                    }
                    override fun postVisitDirectory(dir:Path,exc:IOException?):java.nio.file.FileVisitResult{
                        if(exc!=null)throw exc
                        Files.deleteIfExists(dir);return java.nio.file.FileVisitResult.CONTINUE
                    }
                })
            }
        }
    }
    /** Validate supported inner archive payloads without installing them. Caller owns
     * the private staged directory and must discard it on every exit. */
    fun validateStaged(staged:StagedArchiveBackup,password:CharArray,guard:()->Unit={}){
        guard()
        val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
        try{
            ArchiveRestoreValidation.validate(staged.directory,SecretKeySpec(raw,"AES"),guard)
            guard()
        }finally{raw.fill(0)}
    }
    private fun read(input:InputStream,password:CharArray,directory:Path?,guard:()->Unit,progress:(Long)->Unit={}):Pair<ByteArray,ArchiveBackupReport>{
        guard()
        val rawIn=DataInputStream(input)
        if(rawIn.readInt()!=MAGIC)throw IOException("Unknown backup format")
        val envelope=ByteArray(PasswordKeyEnvelope.ENVELOPE_SIZE).also(rawIn::readFully)
        val raw=PasswordKeyEnvelope.unwrap(password,envelope)
        val auth=try{mac(raw)}finally{raw.fill(0)}
        guard()
        auth.update(header(envelope))
        val data=DataInputStream(authenticatedIn(input,auth))
        val limits=Limits()
        val seen=HashSet<String>()
        val buffer=ByteArray(BUFFER)
        try{
            while(true){
                guard()
                val marker=data.readUnsignedByte()
                if(marker==0)break
                if(marker!=1)throw IOException("Invalid backup marker")
                val name=data.readUTF()
                if(!allowed(name)||!seen.add(name))throw IOException("Invalid backup path")
                val size=data.readLong()
                limits.add(size)
                val reportProgress:(Long)->Unit={done->progress(limits.bytes-size+done)}
                if(directory==null)transfer(data,null,size,guard,buffer,reportProgress)
                else{
                    val file=directory.resolve(name)
                    Files.createDirectories(file.parent)
                    if(size>Files.getFileStore(directory).usableSpace-16L*1024*1024)
                        throw IOException("Insufficient restore storage")
                    // Private staging, no overwrite. Sync before publication.
                    Files.createFile(file)
                    FileOutputStream(file.toFile()).use{
                        transfer(data,it,size,guard,buffer,reportProgress)
                        it.fd.sync()
                    }
                }
            }
            val tag=ByteArray(32).also(rawIn::readFully)
            if(!MessageDigest.isEqual(tag,auth.doFinal())||rawIn.read()!=-1)throw IOException("Backup authentication failed")
            // Verify mandatory sibling pairs before exposing a staged snapshot.
            for(name in seen){
                guard()
                val p=name.split('/')
                if(p.size==2&&("${p[0]}/audio.enc" !in seen||"${p[0]}/meta.enc" !in seen))throw IOException("Incomplete archive record")
                if(p.size==3&&(".p2p-recordings/${p[1]}/key.enc" !in seen||
                    ".p2p-recordings/${p[1]}/${p[1]}.pcm.enc" !in seen))throw IOException("Incomplete pending record")
            }
            guard()
            return envelope to limits.report()
        }finally{buffer.fill(0)}
    }
}
