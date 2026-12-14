// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** Versioned bounded private snapshots. Digest detects corruption, not malicious rewriting.
 * Manual rules and dataset state have different type identifiers and independent files. */
object ScreeningStorageCodec {
    private const val MAGIC=0x44505331
    private const val RULES=1
    private const val DATASET=2
    private const val DIGEST_BYTES=32
    const val RULES_LIMIT=64*1024
    const val DATASET_LIMIT=2*ScreeningDataset.MAX_BYTES+128

    fun boundedRead(input:InputStream,limit:Int):ByteArray{
        require(limit in 1..DATASET_LIMIT)
        val out=ByteArrayOutputStream()
        val buffer=ByteArray(4096)
        while(true){
            val count=input.read(buffer)
            if(count<0)break
            require(count>0&&count<=limit-out.size())
            out.write(buffer,0,count)
        }
        return out.toByteArray()
    }
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun frame(type:Int,limit:Int,body:DataOutputStream.()->Unit):ByteArray{
        val out=ByteArrayOutputStream()
        DataOutputStream(out).use{it.writeInt(MAGIC);it.writeByte(type);it.body()}
        val payload=out.toByteArray()
        require(payload.size<=limit-DIGEST_BYTES)
        return payload+digest(payload)
    }
    private fun <T> unframe(bytes:ByteArray,type:Int,limit:Int,body:DataInputStream.()->T):T{
        require(bytes.size in (5+DIGEST_BYTES)..limit)
        val payload=bytes.copyOfRange(0,bytes.size-DIGEST_BYTES)
        require(MessageDigest.isEqual(digest(payload),bytes.copyOfRange(payload.size,bytes.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use{
            require(it.readInt()==MAGIC&&it.readUnsignedByte()==type)
            val value=it.body()
            require(it.read()==-1)
            value
        }
    }
    private fun DataInputStream.flag():Boolean=when(readUnsignedByte()){
        0->false
        1->true
        else->throw IllegalArgumentException("Invalid flag")
    }
    fun encodeRules(rules:LocalScreeningPolicy.Rules):ByteArray=frame(RULES,RULES_LIMIT){
        writeBoolean(rules.enabled)
        val rows=LocalScreeningPolicy.encode(rules).sorted()
        writeInt(rows.size)
        for(row in rows)writeUTF(row)
    }
    fun decodeRules(bytes:ByteArray):LocalScreeningPolicy.Rules=unframe(bytes,RULES,RULES_LIMIT){
        val enabled=flag()
        val count=readInt()
        require(count in 0..LocalScreeningPolicy.MAX_RULES)
        val rows=linkedSetOf<String>()
        repeat(count){require(rows.add(readUTF()))}
        requireNotNull(LocalScreeningPolicy.decode(enabled,rows))
    }
    private fun DataOutputStream.snapshot(value:ScreeningDataset.Snapshot?){
        if(value==null){writeInt(0);return}
        val bytes=value.file.toByteArray(Charsets.UTF_8)
        require(ScreeningDataset.parse(bytes)==value)
        writeInt(bytes.size);write(bytes)
    }
    private fun DataInputStream.snapshot():ScreeningDataset.Snapshot?{
        val length=readInt()
        if(length==0)return null
        require(length in 1..ScreeningDataset.MAX_BYTES&&length<=available())
        return ScreeningDataset.parse(ByteArray(length).also{readFully(it)})
    }
    fun encodeDataset(state:ScreeningDataset.State):ByteArray=frame(DATASET,DATASET_LIMIT){
        require(!state.enabled||state.active!=null)
        writeBoolean(state.enabled);snapshot(state.active);snapshot(state.previous)
    }
    fun decodeDataset(bytes:ByteArray):ScreeningDataset.State=unframe(bytes,DATASET,DATASET_LIMIT){
        val enabled=flag();val active=snapshot();val previous=snapshot()
        require(!enabled||active!=null)
        ScreeningDataset.State(active,previous,enabled)
    }
}
