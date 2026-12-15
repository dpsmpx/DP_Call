// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Local incoming P2P rules. Exact canonical identity only; never matches a phone number,
 * display name, prefix, substring or a different public key. */
object PeerBlockRules {
    const val MAX_RULES = 2000
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    fun canonical(raw: String): String? {
        if (raw.length > 200) return null
        val code = raw.trim()
        if (code.length != 52 || code.any { it !in ALPHABET && it !in 'a'..'z' }) return null
        return code.uppercase().takeIf { it.all { ch -> ch in ALPHABET } && it.last() in "0G" }
    }
    fun contains(rules: Set<String>, raw: String): Boolean = canonical(raw)?.let { it in rules } == true
    fun update(rules: Set<String>, raw: String, block: Boolean): Set<String>? {
        val code = canonical(raw) ?: return null
        if (!block) return rules - code
        if (code in rules) return rules
        if (rules.size >= MAX_RULES) return null
        return rules + code
    }
    fun decode(raw: Set<String>): Set<String> = raw.mapNotNull(::canonical).toSet()
}
