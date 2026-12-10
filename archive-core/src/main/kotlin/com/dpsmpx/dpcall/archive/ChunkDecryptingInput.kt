// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.InputStream
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.SecretKey

/** Bounded pull reader for DPC1. Each chunk is authenticated before delivery.
 * Complete authentication requires reading through EOF; close alone is not verification. */
internal class ChunkDecryptingInput(
    input:InputStream,private val key:SecretKey,context:ByteArray,
    private val maximum:Long,private val guard:()->Unit
):InputStream(){
    private val data=DataInputStream(input)
    private val aadContext=context.copyOf()
    private var clear=ByteArray(0)
    private var offset=0
    private var ordinal=0L
    private var total=0L
    private var ended=false
    private var closed=false
    init {
        try{
            guard()
            if(data.readInt()!=AuthenticatedChunks.MAGIC)throw IOException("Unsupported archive container")
        }catch(e:Exception){close();throw e}
    }
    private fun advance():Boolean {
        check(!closed)
        guard()
        if(offset<clear.size)return true
        clear.fill(0);clear=ByteArray(0);offset=0
        if(ended)return false
        val length=data.readInt()
        if(length !in 0..AuthenticatedChunks.BLOCK || length.toLong()>maximum-total)
            throw IOException("Invalid archive chunk length")
        val nonce=ByteArray(AuthenticatedChunks.NONCE).also(data::readFully)
        val cipher=ByteArray(length+AuthenticatedChunks.TAG).also(data::readFully)
        clear=AuthenticatedChunks.crypt(Cipher.DECRYPT_MODE,key,nonce,
            AuthenticatedChunks.aad(aadContext,ordinal,length),cipher,cipher.size)
        if(length==0){
            if(data.read()!=-1)throw IOException("Trailing ciphertext")
            ended=true;guard();return false
        }
        total+=length;ordinal++
        return true
    }
    override fun read():Int {
        if(!advance())return -1
        return clear[offset++].toInt() and 255
    }
    override fun read(b:ByteArray,off:Int,len:Int):Int{
        require(off>=0 && len>=0 && off<=b.size-len)
        if(len==0)return 0
        if(!advance())return -1
        val n=minOf(len,clear.size-offset)
        clear.copyInto(b,off,offset,offset+n);offset+=n
        return n
    }
    override fun close(){
        if(closed)return
        closed=true;clear.fill(0);aadContext.fill(0);data.close()
    }
}
