// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataOutputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey

/** Push counterpart of AuthenticatedChunks.encrypt; identical DPC1 framing.
 * Single worker thread only. No IO in audio callbacks. Caller owns the file.
 * close without finish never writes the authenticated end marker. */
internal class ChunkEncryptingOutput(
    output:OutputStream, private val key:SecretKey, context:ByteArray
):OutputStream() {
    private val out=DataOutputStream(output)
    private val aadContext=context.copyOf()
    private val buffer=ByteArray(AuthenticatedChunks.BLOCK)
    private val random=SecureRandom()
    private var used=0
    private var ordinal=0L
    private var done=false
    init {out.writeInt(AuthenticatedChunks.MAGIC)}
    override fun write(value:Int){
        check(!done)
        buffer[used++]=value.toByte()
        if(used==buffer.size)emit(used)
    }
    override fun write(bytes:ByteArray,off:Int,len:Int){
        check(!done)
        require(off>=0 && len>=0 && off<=bytes.size-len)
        var at=off
        val end=off+len
        while(at<end){
            val n=minOf(end-at,buffer.size-used)
            bytes.copyInto(buffer,used,at,at+n)
            used+=n;at+=n
            if(used==buffer.size)emit(used)
        }
    }
    private fun emit(length:Int){
        val nonce=ByteArray(AuthenticatedChunks.NONCE).also(random::nextBytes)
        try{
            val encrypted=AuthenticatedChunks.crypt(Cipher.ENCRYPT_MODE,key,nonce,
                AuthenticatedChunks.aad(aadContext,ordinal,length),buffer,length)
            out.writeInt(length);out.write(nonce);out.write(encrypted)
            ordinal=Math.addExact(ordinal,1L)
        }finally{
            buffer.fill(0);used=0
        }
    }
    fun finish(){
        check(!done)
        try{
            if(used>0)emit(used)
            emit(0)
            out.flush()
        }finally{close()}
    }
    override fun close(){
        done=true
        buffer.fill(0);used=0
        aadContext.fill(0)
    }
}
