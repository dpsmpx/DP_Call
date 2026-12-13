// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import android.content.Context
import com.dpsmpx.dpcall.archive.PeerBlockRules
import com.dpsmpx.dpcall.util.CodeValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Private, device-local rules, available synchronously before the first incoming call.
 * No contact lookup, cloud request, signaling reply or dependence on contact existence. */
internal class PeerBlockStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("peer_block_rules", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(PeerBlockRules.decode(prefs.getStringSet("codes", emptySet()).orEmpty()))
    val rules = mutable.asStateFlow()
    fun blocks(code: String): Boolean = PeerBlockRules.contains(rules.value, code)

    @Synchronized
    fun setBlocked(raw: String, block: Boolean): Boolean {
        val code = PeerBlockRules.canonical(raw) ?: return false
        // New rules must represent a real public key; removal must remain possible.
        if (block && !CodeValidator.isValid(code)) return false
        val next = PeerBlockRules.update(mutable.value, code, block) ?: return false
        if (next == mutable.value) return true
        // SharedPreferences applies to its in-process map before scheduling disk persistence.
        prefs.edit().putStringSet("codes", next.toSet()).apply()
        mutable.value = next
        return true
    }
    companion object {
        @Volatile private var instance: PeerBlockStore? = null
        fun get(context: Context): PeerBlockStore = instance ?: synchronized(this) {
            instance ?: PeerBlockStore(context).also { instance = it }
        }
    }
}
