// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Local file format. Hash covers exact UTF-8 payload bytes, not source authenticity.
 * Metadata is supplied by the publisher, not a proof of redistribution rights. */
object ScreeningDataset {
    const val MAX_BYTES = 256 * 1024
    const val MAX_NUMBERS = 5000
    data class Metadata(val source: String, val url: String, val license: String,
                        val version: String, val coverage: String, val attribution: String, val sha256: String)
    data class Snapshot(val metadata: Metadata, val numbers: Set<String>, val file: String)
    data class State(val active: Snapshot? = null, val previous: Snapshot? = null, val enabled: Boolean = false)

    private fun utf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun parse(bytes: ByteArray): Snapshot {
        require(bytes.size in 1..MAX_BYTES)
        val text = utf8(bytes)
        val boundary = text.indexOf("\n\n")
        require(boundary in 1..4096)
        val headers = text.substring(0,boundary).split('\n')
        require(headers.size == 8 && headers.first() == "DPCALL-SPAM-1")
        val keys = listOf("source","url","license","version","coverage","attribution","sha256")
        val values = keys.mapIndexed { i,key ->
            val row = headers[i+1]
            require(row.startsWith("$key: "))
            row.substring(key.length+2).also { value ->
                require(value.length in 1..512 && value == value.trim() &&
                    value.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
            }
        }
        val metadata = Metadata(values[0],values[1],values[2],values[3],values[4],values[5],values[6])
        val uri = URI(metadata.url)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null)
        require(metadata.sha256.matches(Regex("[0-9a-f]{64}")))
        val payload = text.substring(boundary+2)
        require(sha256(payload.toByteArray(Charsets.UTF_8)) == metadata.sha256)
        val numbers = linkedSetOf<String>()
        val lines = payload.split('\n')
        for ((i,line) in lines.withIndex()) {
            if (i == lines.lastIndex && line.isEmpty()) continue
            require(LocalScreeningPolicy.number(line) == line)
            require(line.startsWith("+")) // no implicit country matching in distributed datasets
            require(numbers.add(line) && numbers.size <= MAX_NUMBERS)
        }
        require(numbers.isNotEmpty())
        return Snapshot(metadata,numbers.toSet(),text)
    }

    /** New snapshot is always inactive until separately enabled; retain one prior version. */
    fun install(state: State, expected: State, candidate: Snapshot): State {
        require(state == expected)
        val verified = parse(candidate.file.toByteArray(Charsets.UTF_8))
        require(verified == candidate)
        require(state.active?.metadata?.sha256 != verified.metadata.sha256)
        return State(verified,state.active,false)
    }
    fun rollback(state: State): State {
        require(state.previous != null)
        return State(state.previous,state.active,false)
    }
    fun enable(state: State, enabled: Boolean): State {
        require(!enabled || state.active != null)
        return state.copy(enabled = enabled)
    }
    fun blocks(rules: LocalScreeningPolicy.Rules?, dataset: State?, role: Boolean,
               incoming: Boolean, presented: Boolean, raw: String?, emergency: Boolean?): Boolean {
        if (rules?.enabled != true || !role || !incoming || !presented || emergency != false) return false
        val number = raw?.let(LocalScreeningPolicy::number) ?: return false
        return when (rules.entries[number]) {
            LocalScreeningPolicy.Action.ALLOW -> false
            LocalScreeningPolicy.Action.BLOCK -> true
            null -> dataset?.enabled == true && dataset.active?.numbers?.contains(number) == true
        }
    }
}
