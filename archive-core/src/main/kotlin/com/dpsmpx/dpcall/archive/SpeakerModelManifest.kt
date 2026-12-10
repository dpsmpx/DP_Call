// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Only a reviewed, bundled manifest is accepted by the Android repository.
 * No remote manifest or user-supplied digest can authorize native model loading. */
object SpeakerModelManifest {
    const val ID="vosk-model-spk-0.4"
    const val SOURCE="https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip"
    const val ASSET="verified-speaker-model-v1.txt"
    fun parse(value:String):AsrModel {
        require(value.length<=128)
        val fields=value.trim().split(Regex("\\s+"))
        require(fields.size==2 && fields[0].matches(Regex("[0-9a-f]{64}")))
        val bytes=fields[1].toLong()
        require(bytes in 1..32L*1024*1024)
        return AsrModel(ID,"0.4","vosk-android:0.3.75-speaker","Apache-2.0",fields[0],bytes)
    }
}
