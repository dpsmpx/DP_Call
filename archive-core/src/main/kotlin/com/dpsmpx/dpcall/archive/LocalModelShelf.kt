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
    private fun target(model: AsrModel): Path = root.resolve(model.sha256 + ".weights")

    @Synchronized
    fun install(model: AsrModel, open: () -> InputStream, cancelled: () -> Boolean = { false },
                progress: (Long) -> Unit = {}): Path {
        val dest = target(model)
        if (Files.exists(dest)) {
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
            return dest
        } finally { Files.deleteIfExists(pending) }
    }
    @Synchronized
    fun verified(model: AsrModel, cancelled: () -> Boolean = { false }): Boolean {
        val path = target(model)
        if (!Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(path) != model.bytes) return false
        return Files.newInputStream(path).use { ModelIntegrity.verify(it,model,cancelled) }
    }
    @Synchronized
    fun openVerified(model: AsrModel, cancelled: () -> Boolean = { false }): InputStream {
        if (!verified(model,cancelled)) throw IOException("Model is missing or damaged")
        return Files.newInputStream(target(model))
    }

    @Synchronized
    fun remove(model: AsrModel): Boolean = Files.deleteIfExists(target(model))

    /** Only call at exclusive startup, not during install. */
    @Synchronized
    fun discardInterruptedInstalls() {
        Files.newDirectoryStream(root,".model-*.part").use { files ->
            for (file in files) if (Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file)
        }
    }
}
