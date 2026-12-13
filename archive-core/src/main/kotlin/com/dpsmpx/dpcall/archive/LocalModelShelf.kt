// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** ASR adaptation of DPKS's private content-addressed model shelf design
 * (KnowledgeModelFiles.java): manual install, bounded streaming, free-space
 * reserve, expected digest and atomic publish. No transcript/recording data.
 * A verified file is NOT necessarily executable; runtime validation is separate. */
class LocalModelShelf(private val root: Path, private val reserveBytes: Long = 16L * 1024 * 1024) {
    init { require(reserveBytes >= 0); Files.createDirectories(root) }
    private fun target(model: ModelWeight): Path = root.resolve(model.sha256 + ".weights")

    @Synchronized
    fun install(model: ModelWeight, open: () -> InputStream, cancelled: () -> Boolean = { false },
                progress: (Long) -> Unit = {}): Path {
        if (cancelled()) throw CancellationException("Model install cancelled")
        val dest = target(model)
        if (Files.exists(dest,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            if (!verified(model,cancelled)) throw IOException("Existing model is corrupt; remove it explicitly")
            return dest
        }
        if (Files.getFileStore(root).usableSpace - reserveBytes < model.bytes)
            throw IOException("Insufficient space for model")
        val pending = Files.createTempFile(root,".model-",".part")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var copied = 0L
            open().use { input ->
                FileOutputStream(pending.toFile()).use { out ->
                    while (true) {
                        if (cancelled()) throw CancellationException("Model install cancelled")
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        if (n.toLong() > model.bytes - copied) throw IOException("Model length mismatch")
                        out.write(buffer,0,n)
                        md.update(buffer,0,n)
                        copied += n
                        if (Files.getFileStore(root).usableSpace < reserveBytes) throw IOException("Storage reserve exhausted")
                        progress(copied)
                    }
                    out.fd.sync()
                }
            }
            if (copied != model.bytes || md.digest().joinToString("") { "%02x".format(it.toInt() and 255) } != model.sha256)
                throw IOException("Model integrity mismatch")
            if (cancelled()) throw CancellationException("Model install cancelled")
            Files.move(pending,dest,StandardCopyOption.ATOMIC_MOVE)
            discardPartial(model)
            return dest
        } finally { Files.deleteIfExists(pending) }
    }
    private fun partial(model: ModelWeight): Path = root.resolve("resume-" + model.sha256 + ".part")
    @Synchronized
    fun partialBytes(model: ModelWeight): Long {
        val file = partial(model)
        if (Files.notExists(file)) return 0
        if (!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid checkpoint")
        val size = Files.size(file)
        if (size > model.bytes) throw IOException("Invalid checkpoint size")
        return size
    }
    @Synchronized
    fun discardPartial(model: ModelWeight): Boolean = Files.deleteIfExists(partial(model))

    /** A checkpoint belongs to a trusted model digest, not a mutable URL. */
    @Synchronized
    fun download(model: ModelWeight, transport: ModelTransport, cancelled: () -> Boolean = { false },
                 progress: (Long) -> Unit = {}): Path {
        val dest = target(model)
        if (Files.exists(dest,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            if (!verified(model,cancelled)) throw IOException("Existing model is corrupt; remove it explicitly")
            discardPartial(model)
            return dest
        }
        val pending = partial(model)
        var copied = partialBytes(model)
        fun check() { if (cancelled()) throw CancellationException("Model download cancelled") }
        check()
        if (copied < model.bytes) {
            if (Files.getFileStore(root).usableSpace - reserveBytes < model.bytes-copied)
                throw IOException("Insufficient space for model")
            try {
                transport.open(copied).use { response ->
                    val start = ModelRange.start(response,copied,model.bytes)
                    if (start == 0L && Files.getFileStore(root).usableSpace - reserveBytes + copied < model.bytes)
                        throw IOException("Insufficient space for restarted download")
                    copied = start
                    FileOutputStream(pending.toFile(),start > 0).use { output ->
                        val buffer = ByteArray(64*1024)
                        try {
                            while (true) {
                                check()
                                val n = response.input.read(buffer)
                                if (n < 0) break
                                if (n == 0) continue
                                if (n.toLong() > model.bytes-copied) throw InvalidModelBytes()
                                output.write(buffer,0,n)
                                copied += n
                                if (Files.getFileStore(root).usableSpace < reserveBytes) throw IOException("Storage reserve exhausted")
                                progress(copied)
                            }
                        } finally { output.fd.sync() }
                    }
                }
            } catch (e: InvalidModelBytes) { discardPartial(model); throw e }
        }
        check()
        if (copied != model.bytes) throw IOException("Incomplete download; resume manually")
        val valid = Files.newInputStream(pending).use { ModelIntegrity.verify(it,model,cancelled) }
        if (!valid) { discardPartial(model); throw IOException("Model integrity mismatch") }
        check()
        Files.move(pending,dest,StandardCopyOption.ATOMIC_MOVE)
        return dest
    }
    private class InvalidModelBytes : IOException("Model response exceeds expected length")

    /** Metadata-only inspection by default; a matching size is not a digest check. */
    @Synchronized
    fun inspect(model:ModelWeight,verify:Boolean=false,cancelled:()->Boolean={false}):ModelFileInfo{
        if(cancelled())throw CancellationException("Model inspection cancelled")
        val path=target(model)
        val noFollow=java.nio.file.LinkOption.NOFOLLOW_LINKS
        if(Files.notExists(path,noFollow))return ModelFileInfo(ModelFileState.MISSING,0L)
        if(!Files.isRegularFile(path,noFollow))return ModelFileInfo(ModelFileState.DAMAGED,0L)
        val size=Files.size(path)
        val state=if(size!=model.bytes)ModelFileState.DAMAGED else if(!verify)ModelFileState.PRESENT_UNVERIFIED
            else if(verified(model,cancelled))ModelFileState.VERIFIED else ModelFileState.DAMAGED
        if(cancelled())throw CancellationException("Model inspection cancelled")
        return ModelFileInfo(state,size)
    }

    @Synchronized
    fun verified(model: ModelWeight, cancelled: () -> Boolean = { false }): Boolean {
        val path = target(model)
        if (!Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(path) != model.bytes) return false
        return Files.newInputStream(path).use { ModelIntegrity.verify(it,model,cancelled) }
    }
    @Synchronized
    fun openVerified(model: ModelWeight, cancelled: () -> Boolean = { false }): InputStream {
        if (!verified(model,cancelled)) throw IOException("Model is missing or damaged")
        return Files.newInputStream(target(model))
    }

    @Synchronized
    fun remove(model: ModelWeight): Boolean {
        val removed = Files.deleteIfExists(target(model))
        val discarded = discardPartial(model)
        return removed || discarded
    }

    /** Only call at exclusive startup, not during install. */
    @Synchronized
    fun discardInterruptedInstalls() {
        Files.newDirectoryStream(root,".model-*.part").use { files ->
            for (file in files) if (Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file)
        }
    }
}
