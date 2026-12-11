// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream

/** Extract only a verified known model package into an empty private directory.
 * No links, traversal, overwrite, or unlimited decompression. Caller cleans up on failure. */
object ModelZip {
    fun unpack(input: InputStream, destination: Path, expectedRoot: String,
               cancelled: () -> Boolean = { false }, maxBytes: Long = 512L*1024*1024) : Path =
        extract(input,destination,expectedRoot,cancelled,maxBytes,false)

    fun unpackSpeaker(input:InputStream,destination:Path,cancelled:()->Boolean={false}):Path =
        extract(input,destination,"vosk-model-spk-0.4",cancelled,64L*1024*1024,true)

    private fun extract(input:InputStream,destination:Path,expectedRoot:String,cancelled:()->Boolean,maxBytes:Long,speaker:Boolean):Path {
        require(expectedRoot.matches(Regex("[a-zA-Z0-9._-]+")) && expectedRoot !in listOf(".",".."))
        require(maxBytes > 0)
        Files.createDirectories(destination)
        Files.newDirectoryStream(destination).use { if (it.iterator().hasNext()) throw IOException("Model destination not empty") }
        var entries = 0
        var total = 0L
        val base = destination.toAbsolutePath().normalize()
        val seen = HashSet<String>()
        ZipInputStream(input).use { zip ->
            val buffer = ByteArray(64*1024)
            while (true) {
                if (cancelled()) throw CancellationException("Model unpack cancelled")
                val entry = zip.nextEntry ?: break
                if (++entries > 4096) throw IOException("Too many model entries")
                val name = entry.name.trimEnd('/')
                val parts = name.split('/')
                if (name.length > 512 || parts.firstOrNull() != expectedRoot ||
                    parts.any { it.isBlank() || it == "." || it == ".." || it.any { c -> c == '\\' || c == ':' || c.isISOControl() } } ||
                    !seen.add(name)) throw IOException("Unsafe model archive entry")
                val path = base.resolve(name).normalize()
                if (!path.startsWith(base.resolve(expectedRoot))) throw IOException("Unsafe model path")
                if (entry.isDirectory) Files.createDirectories(path)
                else {
                    if (parts.size < 2) throw IOException("Invalid model root")
                    Files.createDirectories(path.parent)
                    Files.newOutputStream(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use { out ->
                        while (true) {
                            if (cancelled()) throw CancellationException("Model unpack cancelled")
                            val n = zip.read(buffer)
                            if (n < 0) break
                            if (n.toLong() > maxBytes-total) throw IOException("Model unpack size limit")
                            out.write(buffer,0,n)
                            total += n
                            if (Files.getFileStore(base).usableSpace < 16L*1024*1024) throw IOException("Model unpack storage reserve")
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        val model = base.resolve(expectedRoot)
        val requiredFiles=if(speaker) listOf("mfcc.conf","final.ext.raw","mean.vec","transform.mat") else listOf("am/final.mdl","conf/model.conf","conf/mfcc.conf")
        for (required in requiredFiles) {
            val file = model.resolve(required)
            if (!Files.isRegularFile(file) || Files.size(file) == 0L) throw IOException("Incomplete Vosk model")
        }
        if(speaker) return model
        val graph = model.resolve("graph")
        if (!Files.isRegularFile(graph.resolve("HCLG.fst")) &&
            !(Files.isRegularFile(graph.resolve("HCLr.fst")) && Files.isRegularFile(graph.resolve("Gr.fst"))))
            throw IOException("Missing Vosk graph")
        return model
    }
}
