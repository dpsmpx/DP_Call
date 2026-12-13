// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.concurrent.CancellationException

/** Weight integrity is shared by ASR and local language models, not their execution contracts. */
sealed interface ModelWeight{
    val sha256:String
    val bytes:Long
}
enum class ModelFileState { MISSING, PRESENT_UNVERIFIED, VERIFIED, DAMAGED }
data class ModelFileInfo(val state:ModelFileState,val storedBytes:Long)

/** Exact public artifacts measured by CI #163/#166. Installation does not enable inference. */
enum class LocalLanguageModel(val title:String,override val bytes:Long,override val sha256:String,
    val source:String):ModelWeight{
    Q4("Qwen3 0.6B Q4_K_M",396_705_472L,
        "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
        "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/blob/17429132c7b3c2dbe0ec7e06ee085aa89a96994f/Qwen3-0.6B-Q4_K_M.gguf"),
    Q8("Qwen3 0.6B Q8_0",639_446_688L,
        "9465e63a22add5354d9bb4b99e90117043c7124007664907259bd16d043bb031",
        "https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/blob/23749fefcc72300e3a2ad315e1317431b06b590a/Qwen3-0.6B-Q8_0.gguf");
    val license:String get()="Apache-2.0"
}

/** Refuse wrong formats before copying large files; full exact SHA check remains mandatory. */
object GgufHeader{
    fun checked(input:InputStream,cancelled:()->Boolean={false}):InputStream{
        val stream=PushbackInputStream(input,8)
        try{
            val header=ByteArray(8)
            var copied=0
            while(copied<header.size){
                if(cancelled())throw CancellationException("Model import cancelled")
                val n=stream.read(header,copied,header.size-copied)
                if(n<=0)throw IOException("Truncated GGUF header")
                copied+=n
            }
            if(header[0]!=71.toByte()||header[1]!=71.toByte()||header[2]!=85.toByte()||header[3]!=70.toByte()||
                header[4] !in listOf(2.toByte(),3.toByte())||header[5]!=0.toByte()||header[6]!=0.toByte()||
                header[7]!=0.toByte())throw IOException("Unsupported GGUF header")
            if(cancelled())throw CancellationException("Model import cancelled")
            stream.unread(header)
            return stream
        }catch(e:Exception){
            try{stream.close()}catch(close:Exception){e.addSuppressed(close)}
            throw e
        }
    }
}
