// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.crypto.SecretKey

/** Private intermediate PCM journal, not a playable archive recording.
 * One writer on a background worker; no Android permissions, UI or capture hooks.
 * Capture permission is checked per append, independent of finalization authorization.
 * Caller must synchronously stop producers before finish, and discard on any failure.
 */
internal class EncryptedPcmJournal private constructor(
    private val root:Path, private val key:SecretKey, val id:UUID,
    private val stage:Path, private val file:FileOutputStream,
    private val captureAllowed:()->Boolean, private val maxBytes:Long,
    private val reserveAvailable:()->Boolean,
    private val finalReserveAvailable:()->Boolean
):AutoCloseable {
    private val encrypted=ChunkEncryptingOutput(file,key,context(id))
    private val out=DataOutputStream(encrypted)
    private val last= arrayOfNulls<Long>(2)
    private val counts=LongArray(2)
    private var payload=0L
    private var closed=false
    init {out.writeInt(FORMAT);out.writeInt(1)}

    fun append(frame:PcmFrame,bytes:ByteArray){
        // Direct append retains strict fail-closed behavior.
        appendFrame(frame,bytes,false)
    }

    /** A worker drain may end normally when permission is withdrawn between poll
     * and append. Only a permission rejection BEFORE any frame bytes are written
     * is recoverable; I/O, format, encryption and storage errors still abort.
     */
    private fun appendFrame(frame:PcmFrame,bytes:ByteArray,gracefulStop:Boolean):Boolean{
        check(!closed)
        try {
            if(!captureAllowed()){
                if(gracefulStop)return false
                throw SecurityException("Capture permission expired")
            }
            val channel=frame.direction.ordinal
            require(frame.sampleRate in 8_000..48_000 && frame.channels in 1..2 &&
                frame.frames in 1..frame.sampleRate/50)
            require(frame.bytes==frame.frames*frame.channels*2 && frame.bytes<=bytes.size)
            require(last[channel]?.let{frame.timestampNanos>=it}!=false)
            // Bound total plaintext (header, frame metadata, payload and final footer).
            val next=Math.addExact(payload,FRAME_HEADER.toLong()+frame.bytes)
            if(next>maxBytes-HEADER-FOOTER)throw IOException("Recording size limit")
            if(!reserveAvailable())throw IOException("Recording storage reserve")
            // Recheck after potentially slow filesystem queries.
            if(!captureAllowed()){
                if(gracefulStop)return false
                throw SecurityException("Capture permission expired")
            }
            out.writeByte(channel);out.writeLong(frame.timestampNanos)
            out.writeInt(frame.sampleRate);out.writeInt(frame.channels)
            out.writeInt(frame.frames);out.writeInt(frame.bytes)
            out.write(bytes,0,frame.bytes)
            payload=next;last[channel]=frame.timestampNanos;counts[channel]++
            return true
        }catch(e:Exception){abort();throw e}
    }

    /** Drain bounded work from one lane. Wipe worker scratch even on failure. */
    fun drain(buffer:PcmCaptureBuffer,session:PcmCaptureBuffer.Session,
              direction:PcmDirection,scratch:ByteArray,limit:Int=32):Int {
        require(limit in 1..128)
        var count=0
        try{
            repeat(limit){
                val frame=buffer.poll(session,direction,scratch) ?: return count
                try{
                    if(!appendFrame(frame,scratch,true)){
                        // This frame was already removed from the queue.
                        session.drops.incrementAndGet()
                        return count
                    }
                    count++
                }finally{scratch.fill(0)}
            }
            return count
        }catch(e:Exception){abort();throw e}finally{scratch.fill(0)}
    }

    /** Normal stop only, after producers are detached. The separate commit gate
     * is archive write authorization, not the now-ended remote consent lease. */
    fun finish(droppedFrames:Long,commitAllowed:()->Boolean):Path {
        check(!closed)
        try{
            require(droppedFrames>=0)
            if(!commitAllowed())throw SecurityException("Archive write not authorized")
            if(counts.all{it==0L})throw IOException("Empty recording")
            if(!finalReserveAvailable())throw IOException("Recording storage reserve")
            out.writeByte(END);out.writeLong(counts[0]);out.writeLong(counts[1]);out.writeLong(droppedFrames)
            encrypted.finish()
            file.fd.sync()
            file.close()
            if(!commitAllowed())throw SecurityException("Archive write not authorized")
            val target=root.resolve("$id.pcm.enc")
            if(Files.exists(target))throw IOException("Journal already exists")
            Files.move(stage,target,StandardCopyOption.ATOMIC_MOVE)
            closed=true
            return target
        }catch(e:Exception){abort();throw e}
    }

    private fun abort(){
        if(closed)return
        closed=true
        encrypted.close()
        try{file.close()}finally{Files.deleteIfExists(stage)}
    }
    override fun close(){abort()}

    companion object {
        internal const val FORMAT=0x44505031 // DPP1
        internal const val END=255
        private const val HEADER=8L
        private const val FOOTER=25L
        private const val FRAME_HEADER=25
        private const val DEFAULT_MAX=1L*1024*1024*1024
        private fun context(id:UUID)="dp-call-pcm-journal-v1:$id".toByteArray(Charsets.UTF_8)
        fun open(root:Path,key:SecretKey,captureAllowed:()->Boolean,maxBytes:Long=DEFAULT_MAX,
                 reserveAvailable:(()->Boolean)?=null,
                 id:UUID=UUID.randomUUID()):EncryptedPcmJournal {
            require(maxBytes in 128..DEFAULT_MAX)
            if(!captureAllowed())throw SecurityException("Capture permission required")
            Files.createDirectories(root)
            val probe=RecordingStorageProbe({System.nanoTime()/1_000_000L},
                {Files.getFileStore(root).usableSpace>=32L*1024*1024})
            val reserve=reserveAvailable ?: {probe.check()}
            val finalReserve=reserveAvailable ?: {probe.check(force=true)}
            if(!reserve())throw IOException("Recording storage reserve")
            val stage=Files.createTempFile(root,".pcm-$id-",".part")
            var file:FileOutputStream?=null
            try{
                val opened=FileOutputStream(stage.toFile());file=opened
                return EncryptedPcmJournal(root,key,id,stage,opened,captureAllowed,maxBytes,reserve,finalReserve)
            }catch(e:Exception){try{file?.close()}finally{Files.deleteIfExists(stage)};throw e}
        }
        /** Only private discardable sink; authentication of the complete file
         * succeeds on return, never expose output before that. No codec claim. */
        fun copyVerified(root:Path,id:UUID,key:SecretKey,destination:OutputStream,guard:()->Unit){
            guard()
            Files.newInputStream(root.resolve("$id.pcm.enc")).use{
                AuthenticatedChunks.decrypt(it,destination,key,context(id),DEFAULT_MAX)
            }
            guard()
        }
        /** Detect ciphertext leftovers after process death. Never silently delete. */
        fun interruptedCount(root:Path):Int {
            if(Files.notExists(root))return 0
            return Files.newDirectoryStream(root,".pcm-*.part").use{paths->
                paths.count{Files.isRegularFile(it,java.nio.file.LinkOption.NOFOLLOW_LINKS)}
            }
        }
    }
}
