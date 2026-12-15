// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Ephemeral, per-number SIM choice. Never stores account IDs or changes system defaults.
 * An explicit token is usable once, only for the exact input and unchanged live account list. */
class PreDialAccountSelection<T:Any> {
    private val choices = ManagedAccountChoices<T>()
    private var input: String? = null

    fun offer(raw: String, allowed: Boolean, accounts: List<T>, label: (T)->String? = {null}): List<ManagedAccountChoice> {
        clear()
        if (!allowed || DialInput.parse(raw)?.kind != DialInput.Kind.NUMBER) return emptyList()
        input = raw
        return choices.update(accounts, label)
    }

    fun consume(raw: String, token: UUID, allowed: Boolean, current: List<T>): T? {
        val result = if (allowed && raw == input && DialInput.parse(raw)?.kind == DialInput.Kind.NUMBER)
            choices.consume(token, current) else null
        clear()
        return result
    }

    fun clear() { input = null; choices.clear() }
}
