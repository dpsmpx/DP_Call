// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.archive.SpeakerClustering
import kotlinx.serialization.json.*

/** A malformed or low-quality speaker vector never becomes a label. No logging or persistence. */
internal object VoskSpeakerResult {
    fun assign(raw:String,cluster:SpeakerClustering):Int? {
        if(raw.length>2_000_000)return null
        val root=runCatching{Json.parseToJsonElement(raw).jsonObject}.getOrNull() ?: return null
        val frames=(root["spk_frames"] as? JsonPrimitive)?.intOrNull ?: return null
        val vector=root["spk"] as? JsonArray ?: return null
        if(vector.size!=128 || frames<100)return null
        val values=DoubleArray(128)
        return try {
            for(i in values.indices)values[i]=(vector[i] as? JsonPrimitive)?.doubleOrNull ?: return null
            cluster.assign(values,frames)
        } finally {values.fill(0.0)}
    }
}
