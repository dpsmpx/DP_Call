// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Versioned, independently authenticated chunks; authenticated final marker prevents truncation.
 * AAD binds each chunk to record identity, purpose, ordinal and plaintext length.
 * No plaintext temp files and no whole-record allocation. Key must be dedicated to archive encryption.
 */
internal object AuthenticatedChunks {
    internal const val MAGIC = 0x44504331 // DPC1
    internal const val BLOCK = 64 * 1024
    internal const val NONCE = 12
    internal const val TAG = 16
    private val random = SecureRandom()

    data class Digest(val size: Long, val sha256: String)
    internal fun aad(context: ByteArray, index: Long, length: Int): ByteArray =
        ByteBuffer.allocate(context.size + 12).put(context).putLong(index).putInt(length).array()

    internal fun crypt(mode: Int, key: SecretKey, nonce: ByteArray, aad: ByteArray,
                      input: ByteArray, length: Int): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(mode, key, GCMParameterSpec(128, nonce))
        c.updateAAD(aad)
        return c.doFinal(input, 0, length)
    }

    private fun digest(size: Long, md: MessageDigest) = Digest(
        size, md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    )

    fun hash(input:InputStream,guard:()->Unit):Digest{
        val md=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(BLOCK)
        var size=0L
        try{
            while(true){
                guard()
                var n=input.read(buffer)
                if(n==0){val one=input.read();if(one<0)n=-1 else{buffer[0]=one.toByte();n=1}}
                if(n<0)break
                md.update(buffer,0,n)
                size=Math.addExact(size,n.toLong())
            }
            guard()
            return digest(size,md)
        }finally{buffer.fill(0)}
    }

    fun encrypt(input: InputStream, output: OutputStream, key: SecretKey, context: ByteArray): Digest {
        val out = DataOutputStream(output)
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BLOCK)
        var size = 0L
        var ordinal = 0L
        try {
        out.writeInt(MAGIC)
        while (true) {
            var n = input.read(buffer)
            if (n == 0) {
                val one = input.read()
                if (one < 0) n = -1 else { buffer[0] = one.toByte(); n = 1 }
            }
            val length = if (n < 0) 0 else n
            val nonce = ByteArray(NONCE).also(random::nextBytes)
            val encrypted = crypt(Cipher.ENCRYPT_MODE, key, nonce, aad(context, ordinal, length), buffer, length)
            out.writeInt(length)
            out.write(nonce)
            out.write(encrypted)
            if (length == 0) break
            md.update(buffer, 0, length)
            size = Math.addExact(size, length.toLong())
            ordinal++
        }
        out.flush()
        return digest(size, md)
        } finally { buffer.fill(0) }
    }

    /** Output must be a private discardable sink until this method returns successfully. */
    fun decrypt(input: InputStream, output: OutputStream, key: SecretKey,
                context: ByteArray, maxPlaintext: Long = Long.MAX_VALUE): Digest {
        val data = DataInputStream(input)
        if (data.readInt() != MAGIC) throw IOException("Unsupported archive container")
        val md = MessageDigest.getInstance("SHA-256")
        var ordinal = 0L
        var size = 0L
        while (true) {
            val length = data.readInt()
            if (length !in 0..BLOCK || length.toLong() > maxPlaintext - size)
                throw IOException("Invalid archive chunk length")
            val nonce = ByteArray(NONCE).also(data::readFully)
            val encrypted = ByteArray(length + TAG).also(data::readFully)
            val clear = crypt(Cipher.DECRYPT_MODE, key, nonce, aad(context, ordinal, length), encrypted, encrypted.size)
            try {
                if (length == 0) {
                    if (data.read() != -1) throw IOException("Unexpected trailing archive bytes")
                    break
                }
                output.write(clear)
                md.update(clear)
            } finally { clear.fill(0) }
            size = Math.addExact(size, length.toLong())
            ordinal++
        }
        return digest(size, md)
    }
}
