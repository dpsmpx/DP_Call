// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** User-selected local rule file only. No network, automatic activation, or inferred prefixes.
 * Existing explicit rules win (including ALLOW). Preview must still match at commit time. */
object ScreeningRuleImport {
    const val MAX_BYTES = 128 * 1024
    data class Preview(val expected: LocalScreeningPolicy.Rules,
                       val proposed: LocalScreeningPolicy.Rules,
                       val added: Int, val retained: Int, val duplicates: Int)

    fun preview(bytes: ByteArray, current: LocalScreeningPolicy.Rules): Preview {
        require(bytes.size <= MAX_BYTES)
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        val incoming = linkedMapOf<String, LocalScreeningPolicy.Action>()
        var duplicates = 0
        for (line in text.lineSequence()) {
            val row = line.trim()
            if (row.isEmpty() || row.startsWith("#")) continue
            val action = when {
                row.startsWith("A:") -> LocalScreeningPolicy.Action.ALLOW
                row.startsWith("B:") -> LocalScreeningPolicy.Action.BLOCK
                else -> throw IllegalArgumentException("Invalid rule line")
            }
            val key = LocalScreeningPolicy.number(row.substring(2)) ?: throw IllegalArgumentException("Invalid number")
            val previous = incoming.put(key, action)
            require(previous == null || previous == action) { "Conflicting rules" }
            if (previous != null) duplicates++
            require(incoming.size <= LocalScreeningPolicy.MAX_RULES)
        }
        require(incoming.isNotEmpty())
        val next = current.entries.toMutableMap()
        var added = 0
        var retained = 0
        for ((key, action) in incoming) {
            if (key in next) retained++ else { next[key] = action; added++ }
        }
        val proposed = current.copy(entries = next.toMap())
        LocalScreeningPolicy.encode(proposed) // validate bounds and canonical keys before preview
        return Preview(current, proposed, added, retained, duplicates)
    }

    fun apply(current: LocalScreeningPolicy.Rules, preview: Preview): LocalScreeningPolicy.Rules {
        require(current == preview.expected) { "Rules changed; preview again" }
        require(preview.proposed.enabled == current.enabled)
        require(current.entries.all { (key, action) -> preview.proposed.entries[key] == action })
        LocalScreeningPolicy.encode(preview.proposed)
        return preview.proposed
    }
}
