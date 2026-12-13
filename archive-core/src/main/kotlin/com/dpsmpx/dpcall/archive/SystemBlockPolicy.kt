// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** System block list is independent of the app's local screening rules.
 * Never infer an international number or automatically mirror/import rules. */
object SystemBlockPolicy {
    enum class Status { UNKNOWN, NOT_BLOCKED, BLOCKED }
    enum class Action { UNAVAILABLE, ALREADY_BLOCKED, ADD }
    fun number(raw: String): String? = LocalScreeningPolicy.number(raw)

    fun action(raw: String, confirmedNumber: String?, roleHeld: Boolean, userSupported: Boolean,
               foreground: Boolean, emergency: Boolean?, status: Status): Action {
        val number = number(raw) ?: return Action.UNAVAILABLE
        if (number != confirmedNumber || !roleHeld || !userSupported || !foreground ||
            emergency != false || status == Status.UNKNOWN) return Action.UNAVAILABLE
        return if (status == Status.BLOCKED) Action.ALREADY_BLOCKED else Action.ADD
    }
}
