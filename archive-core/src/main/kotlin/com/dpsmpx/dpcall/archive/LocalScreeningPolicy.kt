// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Local exact-number rules. Neither caller identity nor country prefix is inferred. */
object LocalScreeningPolicy {
    const val MAX_RULES = 1000
    enum class Action { ALLOW, BLOCK }
    data class Rules(val enabled: Boolean = false, val entries: Map<String, Action> = emptyMap())

    fun number(raw: String): String? =
        DialInput.parse(raw)?.takeIf { it.kind == DialInput.Kind.NUMBER &&
            it.value.removePrefix("+").length >= 7 }?.value

    /** Reject the entire unreadable snapshot rather than applying a partial block list. */
    fun decode(enabled: Boolean, encoded: Set<String>): Rules? {
        if (encoded.size > MAX_RULES) return null
        val entries = linkedMapOf<String, Action>()
        for (row in encoded) {
            val action = when {
                row.startsWith("A:") -> Action.ALLOW
                row.startsWith("B:") -> Action.BLOCK
                else -> return null
            }
            val key = row.substring(2)
            if (number(key) != key || entries.put(key, action) != null) return null
        }
        return Rules(enabled, entries.toMap())
    }

    fun encode(rules: Rules): Set<String> {
        require(rules.entries.size <= MAX_RULES)
        return rules.entries.mapTo(linkedSetOf()) { (key, action) ->
            require(number(key) == key)
            (if (action == Action.BLOCK) "B:" else "A:") + key
        }
    }

    fun edit(rules: Rules, raw: String, action: Action?): Rules {
        val key = number(raw) ?: throw IllegalArgumentException("Invalid ordinary number")
        val next = rules.entries.toMutableMap()
        if (action == null) next.remove(key) else next[key] = action
        require(next.size <= MAX_RULES)
        return rules.copy(entries = next.toMap())
    }

    /** Unknown emergency classification, unavailable role, corrupt storage or hidden caller: allow. */
    fun shouldBlock(rules: Rules?, roleHeld: Boolean, incoming: Boolean, presented: Boolean,
                    raw: String?, emergency: Boolean?): Boolean {
        if (rules?.enabled != true || !roleHeld || !incoming || !presented || emergency != false) return false
        val key = raw?.let(::number) ?: return false
        return rules.entries[key] == Action.BLOCK
    }
}
